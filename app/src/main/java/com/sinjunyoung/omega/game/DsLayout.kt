package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class DsLayout(val optionValue: String, private val azaharValue: String, @StringRes val labelRes: Int) {
    TopBottom("top-bottom", "default", R.string.game_layout_top_bottom),
    LeftRight("left-right", "side_by_side", R.string.game_layout_left_right),
    Hybrid("hybrid-top", "large_screen", R.string.game_layout_hybrid),
    TopOnly("top", "single_screen", R.string.game_layout_top_only),
    BottomOnly("bottom", "single_screen", R.string.game_layout_bottom_only),
    ;

    fun options(system: GameSystem): Map<String, String> = when (system) {
        GameSystem.N3DS -> mapOf(
            AZAHAR_LAYOUT_KEY to azaharValue,
            AZAHAR_SWAP_KEY to if (this == BottomOnly) "Bottom" else "Top",
        )
        else -> mapOf(OPTION_KEY to optionValue)
    }

    companion object {
        const val OPTION_KEY = "melonds_screen_layout1"
        private const val AZAHAR_LAYOUT_KEY = "citra_layout_option"
        private const val AZAHAR_SWAP_KEY = "citra_swap_screen"
    }
}
