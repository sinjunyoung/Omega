package com.sinjunyoung.omega.ui.library

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomLibrary
import com.sinjunyoung.omega.library.UnsupportedRomException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onPlay: (RomEntry) -> Unit) {
    val context = LocalContext.current
    val library = remember { RomLibrary(context, AppPaths(context)) }
    val scope = rememberCoroutineScope()
    var roms by remember { mutableStateOf<List<RomEntry>>(emptyList()) }
    var refreshKey by remember { mutableStateOf(0) }

    LaunchedEffect(refreshKey) {
        roms = library.list()
    }

    val unsupportedMessage = stringResource(R.string.library_unsupported_rom)
    val importFailedMessage = stringResource(R.string.library_import_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                library.import(uri)
                refreshKey++
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnsupportedRomException) {
                Toast.makeText(context, unsupportedMessage.format(e.fileName), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, importFailedMessage, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                Text(stringResource(R.string.library_add_rom))
            }
        },
    ) { padding ->
        if (roms.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.library_empty))
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(roms, key = { it.file.absolutePath }) { rom ->
                    ListItem(
                        modifier = Modifier.clickable { onPlay(rom) },
                        headlineContent = { Text(rom.displayTitle) },
                        supportingContent = {
                            val core = CoreRegistry.defaultFor(rom.system)?.displayName ?: "-"
                            val details = listOfNotNull(rom.system.displayName, rom.info?.region, core)
                            Text(details.joinToString(" · "))
                        },
                    )
                }
            }
        }
    }
}
