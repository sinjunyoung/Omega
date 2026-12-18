package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class RendererMode(@StringRes val labelRes: Int, val hostValue: String) {
    Vulkan(R.string.game_renderer_vulkan, "vulkan"),
    OpenGL(R.string.game_renderer_opengl, "opengl"),
    ;

    companion object {
        fun defaultFor(system: GameSystem): RendererMode = Vulkan
    }
}
