package com.sinjunyoung.omega.core

enum class GameSystem(val displayName: String, val shortName: String, val extensions: Set<String>) {
    NES("Nintendo Entertainment System", "NES", setOf("nes", "fds")),
    SNES("Super Nintendo", "SNES", setOf("sfc", "smc")),
    GB("Game Boy", "GB", setOf("gb")),
    GBC("Game Boy Color", "GBC", setOf("gbc")),
    GBA("Game Boy Advance", "GBA", setOf("gba")),
    N64("Nintendo 64", "N64", setOf("n64", "z64", "v64")),
    NDS("Nintendo DS", "NDS", setOf("nds")),
    GENESIS("Mega Drive / Genesis", "MD", setOf("md", "gen", "smd")),
    PS1("PlayStation", "PS1", setOf("cue", "chd", "pbp", "m3u")),
    PSP("PlayStation Portable", "PSP", setOf("iso", "cso"));

    companion object {
        fun fromExtension(extension: String): GameSystem? {
            val ext = extension.lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}
