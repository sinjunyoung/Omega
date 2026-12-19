package com.sinjunyoung.omega.ui.home

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

fun GameSystem.tileColor(): Color = when (this) {
    GameSystem.NES -> Color(0xFFB71C1C)
    GameSystem.SNES -> Color(0xFF6A1B9A)
    GameSystem.GB -> Color(0xFF556B2F)
    GameSystem.GBC -> Color(0xFF00897B)
    GameSystem.GBA -> Color(0xFF3949AB)
    GameSystem.WS -> Color(0xFF616161)
    GameSystem.WSC -> Color(0xFF1E88E5)
    GameSystem.NGP -> Color(0xFF455A64)
    GameSystem.NGPC -> Color(0xFF8E24AA)
    GameSystem.PCE -> Color(0xFFE53935)
    GameSystem.PCECD -> Color(0xFFF57C00)
    GameSystem.N64 -> Color(0xFF2E7D32)
    GameSystem.NDS -> Color(0xFF546E7A)
    GameSystem.N3DS -> Color(0xFFC62828)
    GameSystem.SMS -> Color(0xFF1E88E5)
    GameSystem.GG -> Color(0xFF424242)
    GameSystem.GENESIS -> Color(0xFF212121)
    GameSystem.PS1 -> Color(0xFF455A64)
    GameSystem.PS2 -> Color(0xFF1A237E)
    GameSystem.PS3 -> Color(0xFF212121)
    GameSystem.PSP -> Color(0xFF263238)
    GameSystem.VITA -> Color(0xFF0D47A1)
    GameSystem.ARCADE -> Color(0xFF6A1B9A)
    GameSystem.SEGACD -> Color(0xFF37474F)
    GameSystem.SATURN -> Color(0xFF424242)
    GameSystem.DC -> Color(0xFFE65100)
    GameSystem.NAOMI -> Color(0xFFBF360C)
    GameSystem.NAOMI2 -> Color(0xFF8D6E63)
    GameSystem.GC -> Color(0xFF4527A0)
    GameSystem.WII -> Color(0xFF78909C)
    GameSystem.WIIU -> Color(0xFF009AC7)
    GameSystem.XBOX -> Color(0xFF107C10)
    GameSystem.XBOX360 -> Color(0xFF5DC21E)
    GameSystem.MSX -> Color(0xFF5D4037)
    GameSystem.PC98 -> Color(0xFF1565C0)
    GameSystem.EASYRPG -> Color(0xFF00695C)
    GameSystem.RGSS -> Color(0xFF00838F)
}

@get:StringRes
val GameSystem.badgeRes: Int
    get() = when (this) {
        GameSystem.NES -> R.string.system_nes_badge
        GameSystem.SNES -> R.string.system_snes_badge
        GameSystem.GB -> R.string.system_gb_badge
        GameSystem.GBC -> R.string.system_gbc_badge
        GameSystem.WS -> R.string.system_ws_badge
        GameSystem.WSC -> R.string.system_wsc_badge
        GameSystem.NGP -> R.string.system_ngp_badge
        GameSystem.NGPC -> R.string.system_ngpc_badge
        GameSystem.PCE -> R.string.system_pce_badge
        GameSystem.PCECD -> R.string.system_pcecd_badge
        GameSystem.GBA -> R.string.system_gba_badge
        GameSystem.N64 -> R.string.system_n64_badge
        GameSystem.NDS -> R.string.system_nds_badge
        GameSystem.N3DS -> R.string.system_3ds_badge
        GameSystem.SMS -> R.string.system_sms_badge
        GameSystem.GG -> R.string.system_gg_badge
        GameSystem.GENESIS -> R.string.system_genesis_badge
        GameSystem.PS1 -> R.string.system_ps1_badge
        GameSystem.PS2 -> R.string.system_ps2_badge
        GameSystem.PS3 -> R.string.system_ps3_badge
        GameSystem.PSP -> R.string.system_psp_badge
        GameSystem.VITA -> R.string.system_vita_badge
        GameSystem.ARCADE -> R.string.system_arcade_badge
        GameSystem.SEGACD -> R.string.system_segacd_badge
        GameSystem.SATURN -> R.string.system_saturn_badge
        GameSystem.DC -> R.string.system_dc_badge
        GameSystem.NAOMI -> R.string.system_naomi_badge
        GameSystem.NAOMI2 -> R.string.system_naomi2_badge
        GameSystem.GC -> R.string.system_gc_badge
        GameSystem.WII -> R.string.system_wii_badge
        GameSystem.WIIU -> R.string.system_wiiu_badge
        GameSystem.XBOX -> R.string.system_xbox_badge
        GameSystem.XBOX360 -> R.string.system_xbox360_badge
        GameSystem.MSX -> R.string.system_msx_badge
        GameSystem.PC98 -> R.string.system_pc98_badge
        GameSystem.EASYRPG -> R.string.system_easyrpg_badge
        GameSystem.RGSS -> R.string.system_rgss_badge
    }
