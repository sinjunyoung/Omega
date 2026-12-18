package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R

enum class DsLayout(@StringRes val labelRes: Int) {
    TopBottom(R.string.game_layout_top_bottom),
    LeftRight(R.string.game_layout_left_right),
    Hybrid(R.string.game_layout_hybrid),
    TopOnly(R.string.game_layout_top_only),
    BottomOnly(R.string.game_layout_bottom_only),
    Custom(R.string.game_layout_custom),
    ;

    val composedByApp: Boolean get() = this == Custom

    companion object {
        const val MELONDS_KEY = "melonds_screen_layout1"
    }
}
