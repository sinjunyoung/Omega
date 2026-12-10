package com.sinjunyoung.omni.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.sinjunyoung.omni.AppPaths
import com.sinjunyoung.omni.core.GameSystem
import com.sinjunyoung.omni.library.RomEntry
import com.sinjunyoung.omni.ui.game.GameScreen
import com.sinjunyoung.omni.ui.library.LibraryScreen
import java.io.File

@Composable
fun OmniApp(autoplayRomName: String? = null) {
    val context = LocalContext.current
    var playing by remember {
        mutableStateOf(autoplayRomName?.let { resolveRom(File(AppPaths(context).roms, it)) })
    }

    when (val rom = playing) {
        null -> LibraryScreen(onPlay = { playing = it })
        else -> GameScreen(rom = rom, onExit = { playing = null })
    }
}

private fun resolveRom(file: File): RomEntry? {
    if (!file.isFile) {
        return null
    }
    val system = GameSystem.fromExtension(file.extension) ?: return null
    return RomEntry(file, system)
}
