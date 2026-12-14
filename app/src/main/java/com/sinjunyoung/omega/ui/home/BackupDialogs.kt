package com.sinjunyoung.omega.ui.home

import android.content.Context
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.backup.BackupAuthException
import com.sinjunyoung.omega.backup.BackupEntry
import com.sinjunyoung.omega.backup.BackupMode
import com.sinjunyoung.omega.backup.GoogleAuth
import com.sinjunyoung.omega.backup.SaveBackup
import com.sinjunyoung.omega.library.RomEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.FileNotFoundException
import java.util.Date

class SaveBackupUi(private val context: Context, private val scope: CoroutineScope) {
    private val backup = SaveBackup(context)

    var signedIn by mutableStateOf(GoogleAuth.signedIn(context))
        private set

    var busy by mutableStateOf<Int?>(null)
        private set

    var restoreConfirm by mutableStateOf<RestoreConfirm?>(null)

    fun signOut() {
        GoogleAuth.signOut(context)
        signedIn = false
        toast(R.string.backup_signed_out)
    }

    fun backup(rom: RomEntry, mode: BackupMode) {
        run(R.string.backup_uploading) {
            backup.backup(rom, mode)
            toast(R.string.backup_done)
        }
    }

    fun chooseRestore(rom: RomEntry, title: String, mode: BackupMode) {
        run(R.string.backup_listing) {
            val entry = backup.latest(rom, mode)
            if (entry == null) {
                toast(R.string.backup_none)
            } else {
                restoreConfirm = RestoreConfirm(rom, title, entry)
            }
        }
    }

    fun restore(rom: RomEntry, entry: BackupEntry) {
        run(R.string.backup_restoring) {
            backup.restore(rom, entry)
            toast(R.string.backup_restored)
        }
    }

    private fun run(message: Int, block: suspend () -> Unit) {
        if (busy != null) {
            return
        }
        if (!GoogleAuth.configured) {
            toast(R.string.backup_not_configured)
            return
        }
        busy = message
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: FileNotFoundException) {
                toast(R.string.backup_no_files)
            } catch (e: BackupAuthException) {
                toast(context.getString(R.string.backup_sign_in_failed, e.message.orEmpty()))
            } catch (e: Exception) {
                toast(context.getString(R.string.backup_failed, e.message.orEmpty()))
            } finally {
                signedIn = GoogleAuth.signedIn(context)
                busy = null
            }
        }
    }

    private fun toast(message: Int) = toast(context.getString(message))

    private fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    data class RestoreConfirm(val rom: RomEntry, val title: String, val entry: BackupEntry)
}

@Composable
fun SaveBackupDialogs(ui: SaveBackupUi) {
    ui.busy?.let { message ->
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text(stringResource(message))
                }
            },
            confirmButton = {},
        )
    }
    ui.restoreConfirm?.let { confirm ->
        ConfirmDialog(
            title = confirm.title,
            message = stringResource(R.string.backup_restore_confirm, backupModeLabel(confirm.entry.mode), formatTime(confirm.entry.modified)),
            onConfirm = { ui.restore(confirm.rom, confirm.entry) },
            onDismiss = { ui.restoreConfirm = null },
        )
    }
}

@Composable
fun backupModeLabel(mode: BackupMode): String = stringResource(
    when (mode) {
        BackupMode.Save -> R.string.backup_mode_save
        BackupMode.State -> R.string.backup_mode_state
    },
)

@Composable
private fun formatTime(millis: Long): String {
    val context = LocalContext.current
    val date = Date(millis)
    return "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
}
