package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class DsLayout(
    val optionValue: String,
    private val azaharValue: String,
    private val citraValue: String,
    @StringRes val labelRes: Int,
) {
    TopBottom("top-bottom", "default", "Default Top-Bottom Screen", R.string.game_layout_top_bottom),
    LeftRight("left-right", "side_by_side", "Side by Side", R.string.game_layout_left_right),
    Hybrid("hybrid-top", "large_screen", "Large Screen, Small Screen", R.string.game_layout_hybrid),
    TopOnly("top", "single_screen", "Single Screen Only", R.string.game_layout_top_only),
    BottomOnly("bottom", "single_screen", "Single Screen Only", R.string.game_layout_bottom_only),
    Custom("top-bottom", "default", "Default Top-Bottom Screen", R.string.game_layout_custom),
    ;

    fun options(system: GameSystem, coreId: String?): Map<String, String> = when {
        coreId == CITRA -> mapOf(CITRA_LAYOUT_KEY to citraValue, CITRA_SWAP_KEY to swapValue())
        coreId == PANDA -> emptyMap()
        system == GameSystem.N3DS -> mapOf(CITRA_LAYOUT_KEY to azaharValue, CITRA_SWAP_KEY to swapValue())
        else -> mapOf(OPTION_KEY to optionValue)
    }

    private fun swapValue(): String = if (this == BottomOnly) "Bottom" else "Top"

    companion object {
        const val OPTION_KEY = "melonds_screen_layout1"
        private const val CITRA_LAYOUT_KEY = "citra_layout_option"
        private const val CITRA_SWAP_KEY = "citra_swap_screen"
        private const val CITRA = "citra"
        private const val PANDA = "panda3ds"

        fun supported(coreId: String?): Boolean = coreId != PANDA
    }
}
