package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class DsLayout(
    val optionValue: String,
    private val swappedValue: String,
    private val azaharValue: String,
    private val citraValue: String,
    @StringRes val labelRes: Int,
) {
    TopBottom("top-bottom", "bottom-top", "default", "Default Top-Bottom Screen", R.string.game_layout_top_bottom),
    LeftRight("left-right", "right-left", "side_by_side", "Side by Side", R.string.game_layout_left_right),
    Hybrid("hybrid-top", "hybrid-bottom", "large_screen", "Large Screen, Small Screen", R.string.game_layout_hybrid),
    TopOnly("top", "bottom", "single_screen", "Single Screen Only", R.string.game_layout_top_only),
    BottomOnly("bottom", "top", "single_screen", "Single Screen Only", R.string.game_layout_bottom_only),
    Custom("top-bottom", "top-bottom", "default", "Default Top-Bottom Screen", R.string.game_layout_custom),
    ;

    val composedByApp: Boolean get() = this == Custom

    fun options(system: GameSystem, coreId: String?, swapped: Boolean = false): Map<String, String> {
        val swap = swapped && !composedByApp
        return when {
            coreId == CITRA -> mapOf(CITRA_LAYOUT_KEY to citraValue, CITRA_SWAP_KEY to swapValue(swap))
            coreId == PANDA -> emptyMap()
            system == GameSystem.N3DS -> mapOf(CITRA_LAYOUT_KEY to azaharValue, CITRA_SWAP_KEY to swapValue(swap))
            else -> mapOf(OPTION_KEY to if (swap) swappedValue else optionValue)
        }
    }

    private fun swapValue(swap: Boolean): String = if ((this == BottomOnly) != swap) "Bottom" else "Top"

    companion object {
        const val OPTION_KEY = "melonds_screen_layout1"
        private const val CITRA_LAYOUT_KEY = "citra_layout_option"
        private const val CITRA_SWAP_KEY = "citra_swap_screen"
        private const val CITRA = "citra"
        private const val PANDA = "panda3ds"

        fun supported(coreId: String?): Boolean = coreId != PANDA
    }
}
