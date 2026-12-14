package com.sinjunyoung.omega.ui.home

import androidx.compose.ui.graphics.Color
import com.sinjunyoung.omega.core.GameSystem

fun GameSystem.tileColor(): Color = when (this) {
    GameSystem.NES -> Color(0xFFB71C1C)
    GameSystem.SNES -> Color(0xFF6A1B9A)
    GameSystem.GB -> Color(0xFF556B2F)
    GameSystem.GBC -> Color(0xFF00897B)
    GameSystem.GBA -> Color(0xFF3949AB)
    GameSystem.N64 -> Color(0xFF2E7D32)
    GameSystem.NDS -> Color(0xFF546E7A)
    GameSystem.N3DS -> Color(0xFFC62828)
    GameSystem.GENESIS -> Color(0xFF212121)
    GameSystem.PS1 -> Color(0xFF455A64)
    GameSystem.PSP -> Color(0xFF263238)
    GameSystem.ARCADE -> Color(0xFF6A1B9A)
    GameSystem.SEGACD -> Color(0xFF37474F)
    GameSystem.SATURN -> Color(0xFF424242)
    GameSystem.DC -> Color(0xFFE65100)
    GameSystem.NAOMI -> Color(0xFFBF360C)
    GameSystem.NAOMI2 -> Color(0xFF8D6E63)
    GameSystem.GC -> Color(0xFF4527A0)
    GameSystem.WII -> Color(0xFF78909C)
}
