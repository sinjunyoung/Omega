package com.sinjunyoung.omega.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomResolver
import com.sinjunyoung.omega.storage.FileLog
import com.sinjunyoung.omega.storage.StorageMigration
import com.sinjunyoung.omega.storage.UserStorage
import com.sinjunyoung.omega.ui.game.GameScreen
import com.sinjunyoung.omega.ui.esde.EsdeHome
import com.sinjunyoung.omega.ui.home.HomeScreen
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.sinjunyoung.omega.ui.common.BusyCircle

@Composable
fun OmegaApp(autoplayRomName: String? = null, launchPath: String? = null, addSource: String? = null, debugShader: String? = null, onAutoplayDone: () -> Unit = {}) {
    val context = LocalContext.current
    var playing by remember {
        mutableStateOf<RomEntry?>(
            autoplayRomName?.let { name ->
                val paths = AppPaths(context)
                listOf(paths.roms, paths.legacyRoms).map { File(it, name) }.firstOrNull { it.isFile }?.let(RomResolver::resolve)
            } ?: launchPath?.let { path -> File(path).takeIf { it.isFile }?.let(RomResolver::resolve) },
        )
    }
    var storageRoot by remember { mutableStateOf(UserStorage.root(context).path) }
    var migrating by remember { mutableStateOf(playing == null && StorageMigration.pending(context)) }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (playing != null) {
                return@repeatOnLifecycle
            }
            if (withContext(Dispatchers.IO) { StorageMigration.pending(context) }) {
                migrating = true
                withContext(Dispatchers.IO) { StorageMigration.run(context) }
            }
            migrating = false
            storageRoot = UserStorage.root(context).path
            FileLog.start(context.applicationContext)
        }
    }

    if (migrating) {
        MigrationView()
        return
    }

    val saveable = rememberSaveableStateHolder()

    key(storageRoot) {
        when (val rom = playing) {
            null -> if (ThemeSettings.esde != null && addSource == null) {
                saveable.SaveableStateProvider(ESDE_KEY) {
                    EsdeHome(onPlay = { playing = it })
                }
            } else {
                saveable.SaveableStateProvider(HOME_KEY) {
                    HomeScreen(onPlay = { playing = it }, addSource = addSource)
                }
            }
            else -> GameScreen(
                rom = rom,
                debugShader = debugShader?.takeIf { autoplayRomName != null && rom.file.name == autoplayRomName },
                onExit = {
                    playing = null
                    onAutoplayDone()
                },
            )
        }
    }
}

@Composable
private fun MigrationView() {
    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BusyCircle()
        Spacer(modifier = Modifier.height(16.dp))
        Text(stringResource(R.string.storage_migrating), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.storage_migrating_hint, UserStorage.FOLDER),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private const val HOME_KEY = "home"
private const val ESDE_KEY = "esde"
