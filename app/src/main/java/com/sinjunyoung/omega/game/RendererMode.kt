package com.sinjunyoung.omega.game

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class RendererMode(@StringRes val labelRes: Int, private val hostValue: String) {
    Vulkan(R.string.game_renderer_vulkan, "vulkan"),
    OpenGL(R.string.game_renderer_opengl, "opengl"),
    ;

    fun options(system: GameSystem, coreId: String?): Map<String, String> = if (coreId == CITRA || coreId == PANDA) {
        mapOf(HOST_KEY to OpenGL.hostValue)
    } else when (system) {
        GameSystem.N3DS -> mapOf(
            HOST_KEY to hostValue,
            AZAHAR_KEY to if (this == Vulkan) "Vulkan" else "OpenGL",
        )
        GameSystem.PSP -> mapOf(
            HOST_KEY to hostValue,
            PPSSPP_KEY to hostValue,
        )
        GameSystem.PS2 -> mapOf(
            HOST_KEY to hostValue,
            ARMSX2_KEY to if (this == Vulkan) "Vulkan" else "OpenGL",
        )
        GameSystem.PS1 -> when (coreId) {
            BEETLE_PSX -> mapOf(
                HOST_KEY to hostValue,
                BEETLE_KEY to if (this == Vulkan) "hardware_vk" else "hardware_gl",
            )
            SWANSTATION -> mapOf(
                HOST_KEY to hostValue,
                SWANSTATION_KEY to if (this == Vulkan) "Vulkan" else "OpenGL",
            )
            else -> emptyMap()
        }
        GameSystem.GC, GameSystem.WII -> mapOf(HOST_KEY to hostValue)
        else -> emptyMap()
    }

    companion object {
        private const val HOST_KEY = "omega_hw_api"
        private const val AZAHAR_KEY = "citra_graphics_api"
        private const val PPSSPP_KEY = "ppsspp_backend"
        private const val ARMSX2_KEY = "armsx2_renderer"
        private const val BEETLE_KEY = "beetle_psx_hw_renderer"
        private const val SWANSTATION_KEY = "swanstation_GPU_Renderer"

        private const val CITRA = "citra"
        private const val PANDA = "panda3ds"
        private const val BEETLE_PSX = "beetle-psx-hw"
        private const val SWANSTATION = "swanstation"
        private const val PCSX = "pcsx-rearmed"

        fun defaultFor(system: GameSystem): RendererMode = Vulkan

        fun choicesFor(system: GameSystem, coreId: String?): List<RendererMode> = when {
            coreId == CITRA || coreId == PANDA || coreId == PCSX -> emptyList()
            system == GameSystem.PS1 -> entries
            system == GameSystem.N3DS || system == GameSystem.PS2 || system == GameSystem.PSP || system == GameSystem.GC || system == GameSystem.WII -> entries
            else -> emptyList()
        }
    }
}
