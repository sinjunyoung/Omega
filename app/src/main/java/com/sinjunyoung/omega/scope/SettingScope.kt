package com.sinjunyoung.omega.scope

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry

enum class ScopeLevel {
    Auto,
    Global,
    Platform,
    Game,
}

sealed interface SettingScope {
    val origin: ScopeLevel
    val storageKey: String
    val system: GameSystem?

    data object Global : SettingScope {
        override val origin = ScopeLevel.Global
        override val storageKey = "global"
        override val system: GameSystem? = null
    }

    data class Platform(override val system: GameSystem) : SettingScope {
        override val origin = ScopeLevel.Platform
        override val storageKey: String get() = "system_${system.name}"
    }

    data class Game(override val system: GameSystem, val romKey: String) : SettingScope {
        override val origin = ScopeLevel.Game
        override val storageKey: String get() = "game_$romKey"
    }

    companion object {
        fun chainFor(rom: RomEntry): List<SettingScope> = listOf(Game(rom.system, rom.key), Platform(rom.system), Global)

        fun chainFor(system: GameSystem): List<SettingScope> = listOf(Platform(system), Global)
    }
}
