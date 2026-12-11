package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R

enum class DsLayout(val optionValue: String, @StringRes val labelRes: Int) {
    TopBottom("top-bottom", R.string.game_layout_top_bottom),
    LeftRight("left-right", R.string.game_layout_left_right),
    Hybrid("hybrid-top", R.string.game_layout_hybrid),
    TopOnly("top", R.string.game_layout_top_only),
    BottomOnly("bottom", R.string.game_layout_bottom_only),
    ;

    companion object {
        const val OPTION_KEY = "melonds_screen_layout1"
    }
}
