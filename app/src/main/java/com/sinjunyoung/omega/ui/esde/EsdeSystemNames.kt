package com.sinjunyoung.omega.ui.esde

import com.sinjunyoung.omega.core.GameSystem

object EsdeSystemNames {
    fun folder(system: GameSystem): String = when (system) {
        GameSystem.NES -> "famicom"
        GameSystem.SNES -> "sfc"
        GameSystem.GB -> "gb"
        GameSystem.GBC -> "gbc"
        GameSystem.WS -> "wonderswan"
        GameSystem.WSC -> "wonderswancolor"
        GameSystem.NGP -> "ngp"
        GameSystem.NGPC -> "ngpc"
        GameSystem.PCE -> "pcengine"
        GameSystem.PCECD -> "pcenginecd"
        GameSystem.GBA -> "gba"
        GameSystem.N64 -> "n64"
        GameSystem.NDS -> "nds"
        GameSystem.N3DS -> "n3ds"
        GameSystem.SMS -> "mastersystem"
        GameSystem.GG -> "gamegear"
        GameSystem.GENESIS -> "megadrive"
        GameSystem.PS1 -> "psx"
        GameSystem.PS2 -> "ps2"
        GameSystem.PSP -> "psp"
        GameSystem.VITA -> "psvita"
        GameSystem.SEGACD -> "megacd"
        GameSystem.SATURN -> "saturn"
        GameSystem.DC -> "dreamcast"
        GameSystem.NAOMI -> "naomi"
        GameSystem.NAOMI2 -> "naomi2"
        GameSystem.GC -> "gc"
        GameSystem.WII -> "wii"
        GameSystem.WIIU -> "wiiu"
        GameSystem.ARCADE -> "fbneo"
        GameSystem.MSX -> "msx"
        GameSystem.PC98 -> "pc98"
        GameSystem.EASYRPG -> "easyrpg"
        GameSystem.RGSS -> "rgss"
        GameSystem.XBOX -> "xbox"
        GameSystem.XBOX360 -> "xbox360"
    }
}
