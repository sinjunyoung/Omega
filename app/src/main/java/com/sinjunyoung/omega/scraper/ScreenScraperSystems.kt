package com.sinjunyoung.omega.scraper

import com.sinjunyoung.omega.core.GameSystem

/** ScreenScraper's systemeid for each of Omega's systems (as UltimateEnd and batocera's EmulationStation map them). */
object ScreenScraperSystems {
    fun id(system: GameSystem): Int? = when (system) {
        GameSystem.NES -> 3
        GameSystem.SNES -> 4
        GameSystem.GB -> 9
        GameSystem.GBC -> 10
        GameSystem.GBA -> 12
        GameSystem.WS -> 45
        GameSystem.WSC -> 46
        GameSystem.NGP -> 25
        GameSystem.NGPC -> 82
        GameSystem.PCE -> 31
        GameSystem.PCECD -> 114
        GameSystem.N64 -> 14
        GameSystem.NDS -> 15
        GameSystem.N3DS -> 17
        GameSystem.SMS -> 2
        GameSystem.GG -> 21
        GameSystem.GENESIS -> 1
        GameSystem.PS1 -> 57
        GameSystem.PS2 -> 58
        GameSystem.PS3 -> 59
        GameSystem.PSP -> 61
        GameSystem.VITA -> 62
        GameSystem.SEGACD -> 20
        GameSystem.SATURN -> 22
        GameSystem.DC -> 23
        GameSystem.NAOMI -> 56
        GameSystem.NAOMI2 -> 230
        GameSystem.GC -> 13
        GameSystem.WII -> 16
        GameSystem.WIIU -> 18
        GameSystem.XBOX -> 32
        GameSystem.XBOX360 -> 33
        GameSystem.ARCADE -> 75
        GameSystem.MSX -> 113
        GameSystem.PC98 -> 208
        GameSystem.EASYRPG -> 231
        // RPG Maker XP/VX games are PC games ScreenScraper doesn't list as a system.
        GameSystem.RGSS -> null
    }
}
