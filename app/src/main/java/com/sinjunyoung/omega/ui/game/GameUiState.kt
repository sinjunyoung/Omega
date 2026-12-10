package com.sinjunyoung.omega.ui.game

import com.sinjunyoung.omega.core.CoreVideoInfo

sealed interface GameUiState {
    data class Preparing(val progress: Float?) : GameUiState

    data object Loading : GameUiState

    data class Running(val videoInfo: CoreVideoInfo) : GameUiState

    data class Failed(val reason: GameFailure, val detail: String?) : GameUiState
}

enum class GameFailure {
    NoCore,
    UnsupportedCore,
    DownloadFailed,
    LoadFailed,
}
