package com.sinjunyoung.omega.game

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class GraphicsMode(@StringRes val labelRes: Int, val renderer: String?, val scale: Int, val potato: Boolean = false) {
    Auto(R.string.game_graphics_auto, null, 0),
    Potato(R.string.game_graphics_potato, "opengl", 1, potato = true),
    Gpu1x(R.string.game_graphics_gpu_1x, "opengl", 1),
    Gpu2x(R.string.game_graphics_gpu_2x, "opengl", 2),
    Gpu3x(R.string.game_graphics_gpu_3x, "opengl", 3),
    Gpu4x(R.string.game_graphics_gpu_4x, "opengl", 4),
    Software(R.string.game_graphics_software, "software", 1),
    ;

    fun resolve(context: Context, system: GameSystem): GraphicsMode {
        if (this != Auto) {
            return this
        }
        val manager = context.getSystemService(ActivityManager::class.java) ?: return Gpu1x
        val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        val gigabytes = memory.totalMem / (1024.0 * 1024.0 * 1024.0)
        return when {
            manager.isLowRamDevice || gigabytes < LOW_END_GB -> Gpu1x
            system == GameSystem.PSP -> Gpu3x
            else -> Gpu2x
        }
    }

    fun options(context: Context, system: GameSystem, coreId: String?): Map<String, String> {
        val resolved = resolve(context, system)
        val scale = resolved.scale.coerceAtLeast(1)
        if (coreId == CITRA) {
            return mapOf(AZAHAR_RESOLUTION_KEY to if (scale == 1) "1x (Native)" else "${scale}x")
        }
        if (coreId == PANDA) {
            return emptyMap()
        }
        return when (system) {
            GameSystem.NDS -> mapOf(
                MELONDS_RENDERER_KEY to (resolved.renderer ?: "opengl"),
                MELONDS_SCALE_KEY to scale.toString(),
                MELONDS_POTATO_KEY to if (resolved.potato) "enabled" else "disabled",
            )
            GameSystem.PS1 -> when (coreId) {
                BEETLE_PSX -> mapOf(BEETLE_RESOLUTION_KEY to beetleResolution(scale))
                SWANSTATION -> mapOf(SWANSTATION_RESOLUTION_KEY to scale.toString())
                else -> emptyMap()
            }
            GameSystem.PSP -> mapOf(PPSSPP_RESOLUTION_KEY to "${PSP_WIDTH * scale}x${PSP_HEIGHT * scale}")
            GameSystem.PS2 -> mapOf(ARMSX2_RESOLUTION_KEY to "${scale}x")
            GameSystem.N3DS -> mapOf(AZAHAR_RESOLUTION_KEY to scale.toString())
            GameSystem.GC, GameSystem.WII -> mapOf(DOLPHIN_RESOLUTION_KEY to scale.toString())
            GameSystem.N64 -> mapOf(MUPEN_RESOLUTION_KEY to "${N64_WIDTH * scale}x${N64_HEIGHT * scale}")
            else -> emptyMap()
        }
    }

    // Beetle PSX HW only offers 1x, 2x, 4x, 8x and 16x.
    private fun beetleResolution(scale: Int): String = when (scale) {
        1 -> "1x(native)"
        2 -> "2x"
        3, 4 -> "4x"
        else -> "${scale}x"
    }

    fun label(context: Context, system: GameSystem): String {
        val name = context.getString(labelRes)
        if (this == Potato || this == Software) {
            return name
        }
        val native = nativeSize(system) ?: return name
        val scale = resolve(context, system).scale.coerceAtLeast(1)
        return "$name (${native.first * scale}x${native.second * scale})"
    }

    fun sourceScale(context: Context, system: GameSystem, coreId: String?): Int =
        if (choicesFor(system, coreId).isEmpty()) 1 else resolve(context, system).scale.coerceAtLeast(1)

    companion object {
        private const val MELONDS_RENDERER_KEY = "omega_melonds_renderer"
        private const val MELONDS_SCALE_KEY = "omega_melonds_scale"
        private const val MELONDS_POTATO_KEY = "omega_melonds_potato"
        private const val PPSSPP_RESOLUTION_KEY = "ppsspp_internal_resolution"
        private const val AZAHAR_RESOLUTION_KEY = "citra_resolution_factor"
        private const val DOLPHIN_RESOLUTION_KEY = "dolphin_efb_scale"
        private const val MUPEN_RESOLUTION_KEY = "mupen64plus-43screensize"
        private const val ARMSX2_RESOLUTION_KEY = "armsx2_upscale"
        private const val BEETLE_RESOLUTION_KEY = "beetle_psx_hw_internal_resolution"
        private const val SWANSTATION_RESOLUTION_KEY = "swanstation_GPU_ResolutionScale"
        private const val PSP_WIDTH = 480
        private const val PSP_HEIGHT = 272
        private const val N64_WIDTH = 320
        private const val N64_HEIGHT = 240
        private const val PS1_WIDTH = 320
        private const val PS1_HEIGHT = 240
        private const val PS2_WIDTH = 640
        private const val PS2_HEIGHT = 448
        private const val NDS_WIDTH = 256
        private const val NDS_HEIGHT = 192
        private const val N3DS_WIDTH = 400
        private const val N3DS_HEIGHT = 240
        private const val DOLPHIN_WIDTH = 640
        private const val DOLPHIN_HEIGHT = 528
        private const val LOW_END_GB = 7.0

        private const val CITRA = "citra"
        private const val PANDA = "panda3ds"
        private const val MELONDS_DS = "melonds-ds"
        private const val BEETLE_PSX = "beetle-psx-hw"
        private const val SWANSTATION = "swanstation"
        private const val PCSX = "pcsx-rearmed"

        fun choicesFor(system: GameSystem, coreId: String?): List<GraphicsMode> = if (coreId == PANDA || coreId == MELONDS_DS || coreId == PCSX) emptyList() else when (system) {
            GameSystem.NDS -> entries
            GameSystem.PS1 -> if (coreId == BEETLE_PSX) listOf(Auto, Gpu1x, Gpu2x, Gpu4x) else listOf(Auto, Gpu1x, Gpu2x, Gpu3x, Gpu4x)
            GameSystem.PS2, GameSystem.PSP, GameSystem.N3DS, GameSystem.GC, GameSystem.WII, GameSystem.N64 -> listOf(Auto, Gpu1x, Gpu2x, Gpu3x, Gpu4x)
            else -> emptyList()
        }

        private fun nativeSize(system: GameSystem): Pair<Int, Int>? = when (system) {
            GameSystem.NDS -> NDS_WIDTH to NDS_HEIGHT
            GameSystem.PSP -> PSP_WIDTH to PSP_HEIGHT
            GameSystem.PS2 -> PS2_WIDTH to PS2_HEIGHT
            GameSystem.N3DS -> N3DS_WIDTH to N3DS_HEIGHT
            GameSystem.GC, GameSystem.WII -> DOLPHIN_WIDTH to DOLPHIN_HEIGHT
            GameSystem.N64 -> N64_WIDTH to N64_HEIGHT
            GameSystem.PS1 -> PS1_WIDTH to PS1_HEIGHT
            else -> null
        }

        fun appliesLive(system: GameSystem): Boolean = system != GameSystem.NDS && system != GameSystem.N64 && system != GameSystem.PS1
    }
}
