package com.sinjunyoung.omega.ui.game

import com.sinjunyoung.omega.core.CoreVideoInfo

sealed interface GameUiState {
    // The game before is still closing on the core thread
    data object Waiting : GameUiState

    // firmware: the core's system files are being downloaded, after the core
    data class Preparing(val progress: Float?, val firmware: Boolean = false) : GameUiState

    data object Loading : GameUiState

    // A PS3 game's updates and DLC found beside it, not installed yet: install them before it starts?
    data class AskAddOns(val names: List<String>) : GameUiState

    data class Running(val videoInfo: CoreVideoInfo) : GameUiState

    data class Failed(val reason: GameFailure, val detail: String?) : GameUiState
}

enum class GameFailure {
    NoCore,
    UnsupportedCore,
    DownloadFailed,
    LoadFailed,

    /** It ran, then a frame threw and the game stopped where it was. */
    Stopped,
}
