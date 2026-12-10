package com.sinjunyoung.omni.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sinjunyoung.omni.library.RomEntry
import com.sinjunyoung.omni.ui.game.GameScreen
import com.sinjunyoung.omni.ui.library.LibraryScreen

@Composable
fun OmniApp() {
    var playing by remember { mutableStateOf<RomEntry?>(null) }

    when (val rom = playing) {
        null -> LibraryScreen(onPlay = { playing = it })
        else -> GameScreen(rom = rom, onExit = { playing = null })
    }
}
