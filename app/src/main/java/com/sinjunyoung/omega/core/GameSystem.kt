package com.sinjunyoung.omega.core

enum class GameSystem(val displayName: String, val extensions: Set<String>) {
    NES("Nintendo Entertainment System", setOf("nes", "fds")),
    SNES("Super Nintendo", setOf("sfc", "smc")),
    GB("Game Boy", setOf("gb")),
    GBC("Game Boy Color", setOf("gbc")),
    GBA("Game Boy Advance", setOf("gba")),
    N64("Nintendo 64", setOf("n64", "z64", "v64")),
    NDS("Nintendo DS", setOf("nds")),
    GENESIS("Mega Drive / Genesis", setOf("md", "gen", "smd")),
    PS1("PlayStation", setOf("cue", "chd", "pbp", "m3u")),
    PSP("PlayStation Portable", setOf("iso", "cso"));

    companion object {
        fun fromExtension(extension: String): GameSystem? {
            val ext = extension.lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}
