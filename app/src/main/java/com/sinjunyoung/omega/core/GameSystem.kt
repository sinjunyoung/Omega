package com.sinjunyoung.omega.core

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R

enum class GameSystem(
    @StringRes val nameRes: Int,
    @StringRes val shortNameRes: Int,
    val extensions: Set<String>,
    val thumbnailSystem: String,
    val bottomScreen: ClosedFloatingPointRange<Float>? = null,
    val screenWidth: Int = 0,
    val identifiable: Boolean = true,
    val extraThumbnailSystems: List<String> = emptyList(),
) {
    NES(R.string.system_nes, R.string.system_nes_short, setOf("nes", "fds", "unf", "unif"), "Nintendo - Nintendo Entertainment System"),
    SNES(R.string.system_snes, R.string.system_snes_short, setOf("sfc", "smc", "fig", "swc"), "Nintendo - Super Nintendo Entertainment System"),
    GB(R.string.system_gb, R.string.system_gb_short, setOf("gb"), "Nintendo - Game Boy"),
    GBC(R.string.system_gbc, R.string.system_gbc_short, setOf("gbc"), "Nintendo - Game Boy Color"),
    GBA(R.string.system_gba, R.string.system_gba_short, setOf("gba"), "Nintendo - Game Boy Advance"),
    WS(R.string.system_ws, R.string.system_ws_short, setOf("ws"), "Bandai - WonderSwan"),
    WSC(R.string.system_wsc, R.string.system_wsc_short, setOf("wsc"), "Bandai - WonderSwan Color"),
    NGP(R.string.system_ngp, R.string.system_ngp_short, setOf("ngp"), "SNK - Neo Geo Pocket"),
    NGPC(R.string.system_ngpc, R.string.system_ngpc_short, setOf("ngc", "ngpc", "npc"), "SNK - Neo Geo Pocket Color"),
    PCE(R.string.system_pce, R.string.system_pce_short, setOf("pce"), "NEC - PC Engine - TurboGrafx 16"),
    N64(R.string.system_n64, R.string.system_n64_short, setOf("n64", "z64", "v64"), "Nintendo - Nintendo 64"),
    NDS(R.string.system_nds, R.string.system_nds_short, setOf("nds"), "Nintendo - Nintendo DS", 0f..1f, 256),
    N3DS(R.string.system_3ds, R.string.system_3ds_short, setOf("3ds", "cci", "cxi", "bcci", "bcxi", "3dsx", "zcci", "zcxi", "z3dsx"), "Nintendo - Nintendo 3DS", 0.1f..0.9f, 400),
    SMS(R.string.system_sms, R.string.system_sms_short, setOf("sms"), "Sega - Master System - Mark III"),
    GG(R.string.system_gg, R.string.system_gg_short, setOf("gg"), "Sega - Game Gear"),
    GENESIS(R.string.system_genesis, R.string.system_genesis_short, setOf("md", "gen", "smd"), "Sega - Mega Drive - Genesis"),
    PS1(R.string.system_ps1, R.string.system_ps1_short, emptySet(), "Sony - PlayStation"),
    PS2(R.string.system_ps2, R.string.system_ps2_short, emptySet(), "Sony - PlayStation 2"),
    // Discs (.iso) by PS3_DISC.SFB in their root, disc dump folders by their PS3_DISC.SFB, installed games by their PARAM.SFO
    PS3(R.string.system_ps3, R.string.system_ps3_short, emptySet(), "Sony - PlayStation 3"),
    PSP(R.string.system_psp, R.string.system_psp_short, setOf("cso"), "Sony - PlayStation Portable"),
    VITA(R.string.system_vita, R.string.system_vita_short, setOf("vpk"), "Sony - PlayStation Vita"),
    PCECD(R.string.system_pcecd, R.string.system_pcecd_short, emptySet(), "NEC - PC Engine CD - TurboGrafx-CD"),
    SEGACD(R.string.system_segacd, R.string.system_segacd_short, emptySet(), "Sega - Mega-CD - Sega CD"),
    SATURN(R.string.system_saturn, R.string.system_saturn_short, emptySet(), "Sega - Saturn"),
    DC(R.string.system_dc, R.string.system_dc_short, setOf("gdi", "cdi"), "Sega - Dreamcast"),
    NAOMI(R.string.system_naomi, R.string.system_naomi_short, emptySet(), "Sega - Naomi"),
    NAOMI2(R.string.system_naomi2, R.string.system_naomi2_short, emptySet(), "Sega - Naomi 2"),
    GC(R.string.system_gc, R.string.system_gc_short, setOf("gcm"), "Nintendo - GameCube"),
    WII(R.string.system_wii, R.string.system_wii_short, setOf("wbfs", "wad"), "Nintendo - Wii"),
    WIIU(R.string.system_wiiu, R.string.system_wiiu_short, setOf("wud", "wux", "wua", "rpx"), "Nintendo - Wii U"),
    XBOX(R.string.system_xbox, R.string.system_xbox_short, emptySet(), "Microsoft - Xbox"),
    // Discs (.iso) by their default.xex, extracted games by their default.xex, packages (Games on Demand, Arcade) by their header
    XBOX360(R.string.system_xbox360, R.string.system_xbox360_short, setOf("zar", "xcp"), "Microsoft - Xbox 360"),
    ARCADE(R.string.system_arcade, R.string.system_arcade_short, emptySet(), "FBNeo - Arcade Games"),
    // MSX and MSX2 games share one system: a ROM does not say which machine it needs, and an MSX2+ machine runs both.
    MSX(R.string.system_msx, R.string.system_msx_short, setOf("rom", "mx1", "mx2", "dsk", "cas"), "Microsoft - MSX", extraThumbnailSystems = listOf("Microsoft - MSX2")),
    PC98(R.string.system_pc98, R.string.system_pc98_short, emptySet(), "NEC - PC-98", identifiable = false),
    EASYRPG(R.string.system_easyrpg, R.string.system_easyrpg_short, emptySet(), "RPG Maker 2000 - 2003", identifiable = false),
    RGSS(R.string.system_rgss, R.string.system_rgss_short, emptySet(), "RPG Maker XP - VX - VX Ace", identifiable = false);

    val isDualScreen: Boolean get() = bottomScreen != null

    val hasAnalogStick: Boolean get() = this in ANALOG

    val isRomsetArcade: Boolean get() = this == ARCADE || this == NAOMI || this == NAOMI2

    val thumbnailSystems: List<String> get() = listOf(thumbnailSystem) + extraThumbnailSystems

    companion object {
        private val ANALOG = setOf(N64, PS2, PS3, PSP, VITA, N3DS, DC, NAOMI, NAOMI2, GC, WII, WIIU, XBOX, XBOX360)

        fun fromExtension(extension: String): GameSystem? {
            val ext = extension.lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}
