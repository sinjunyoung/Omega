package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.net.NetException
import com.sinjunyoung.omega.net.NetPaths
import com.sinjunyoung.omega.net.NetShare
import com.sinjunyoung.omega.net.Smb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Adds a Samba shared folder: server, share and folder (or one smb://server/share/folder address
 * pasted into the server field), and an account or none for guest access. The share is signed in
 * to and listed before it is added, so a typo shows up here and not as an empty library.
 */
@Composable
fun NetworkShareDialog(onAdd: (NetShare) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf("") }
    var share by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }

    fun typed(): NetShare {
        val address = SmbAddress.parse(host)
        return NetShare(
            id = "",
            host = address?.host ?: host.trim(),
            share = share.trim().trim('/', '\\').ifEmpty { address?.share.orEmpty() },
            folder = NetPaths.normalizeFolder(folder.ifBlank { address?.folder.orEmpty() }),
            user = user.trim(),
            password = if (user.isBlank()) "" else password,
            domain = "",
        )
    }

    val candidate = typed()
    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        title = { Text(stringResource(R.string.network_add_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.network_host)) },
                    placeholder = { Text("192.168.0.10") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = share,
                    onValueChange = {
                        share = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.network_share)) },
                    placeholder = { Text("Roms") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = folder,
                    onValueChange = {
                        folder = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.network_folder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = {
                        user = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.network_user)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (user.isNotBlank()) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            error = null
                        },
                        label = { Text(stringResource(R.string.network_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = when {
                        checking -> stringResource(R.string.network_checking)
                        error != null -> stringResource(error!!)
                        else -> stringResource(R.string.network_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !checking && candidate.host.isNotEmpty() && candidate.share.isNotEmpty(),
                onClick = {
                    checking = true
                    error = null
                    scope.launch {
                        val failure = withContext(Dispatchers.IO) {
                            try {
                                Smb.test(candidate)
                                null
                            } catch (e: NetException) {
                                when (e.reason) {
                                    NetException.Reason.HOST -> R.string.network_error_host
                                    NetException.Reason.LOGIN -> R.string.network_error_login
                                    NetException.Reason.SHARE -> R.string.network_error_share
                                }
                            } catch (e: Exception) {
                                R.string.network_error_folder
                            }
                        }
                        checking = false
                        if (failure == null) {
                            onAdd(candidate)
                            onDismiss()
                        } else {
                            error = failure
                        }
                    }
                },
            ) { Text(stringResource(R.string.network_add)) }
        },
        dismissButton = { TextButton(enabled = !checking, onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** smb://server/share/folder, \\server\share\folder or server/share, as copied from a file manager or Explorer. */
internal data class SmbAddress(val host: String, val share: String, val folder: String) {
    companion object {
        fun parse(text: String): SmbAddress? {
            val trimmed = text.trim()
            val body = when {
                trimmed.startsWith("smb://", ignoreCase = true) -> trimmed.substring(6)
                trimmed.startsWith("\\\\") -> trimmed.substring(2)
                trimmed.contains('/') || trimmed.contains('\\') -> trimmed
                else -> return null
            }
            val parts = body.replace('\\', '/').split('/').filter { it.isNotBlank() }
            val host = parts.firstOrNull()?.substringAfterLast('@') ?: return null
            return SmbAddress(host, parts.getOrNull(1).orEmpty(), parts.drop(2).joinToString("/"))
        }
    }
}
