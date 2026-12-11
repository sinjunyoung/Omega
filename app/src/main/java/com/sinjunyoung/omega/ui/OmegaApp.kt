package com.sinjunyoung.omega.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomResolver
import com.sinjunyoung.omega.ui.game.GameScreen
import com.sinjunyoung.omega.ui.home.HomeScreen
import java.io.File

@Composable
fun OmegaApp(autoplayRomName: String? = null, addSource: String? = null, onAutoplayDone: () -> Unit = {}) {
    val context = LocalContext.current
    var playing by remember {
        mutableStateOf<RomEntry?>(autoplayRomName?.let { RomResolver.resolve(File(AppPaths(context).roms, it)) })
    }

    when (val rom = playing) {
        null -> HomeScreen(onPlay = { playing = it }, addSource = addSource)
        else -> GameScreen(
            rom = rom,
            onExit = {
                playing = null
                onAutoplayDone()
            },
        )
    }
}
