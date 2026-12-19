package com.sinjunyoung.omega.game

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.platform.CoreProfiles

enum class GraphicsMode(@StringRes val labelRes: Int, val renderer: String?, val scale: Int, val potato: Boolean = false) {
    Auto(R.string.game_graphics_auto, null, 0),
    Potato(R.string.game_graphics_potato, "opengl", 1, potato = true),
    Gpu1x(R.string.game_graphics_gpu_n, "opengl", 1),
    Gpu2x(R.string.game_graphics_gpu_n, "opengl", 2),
    Gpu3x(R.string.game_graphics_gpu_n, "opengl", 3),
    Gpu4x(R.string.game_graphics_gpu_n, "opengl", 4),
    Gpu5x(R.string.game_graphics_gpu_n, "opengl", 5),
    Gpu6x(R.string.game_graphics_gpu_n, "opengl", 6),
    Gpu7x(R.string.game_graphics_gpu_n, "opengl", 7),
    Gpu8x(R.string.game_graphics_gpu_n, "opengl", 8),
    Gpu9x(R.string.game_graphics_gpu_n, "opengl", 9),
    Gpu10x(R.string.game_graphics_gpu_n, "opengl", 10),
    Gpu11x(R.string.game_graphics_gpu_n, "opengl", 11),
    Gpu12x(R.string.game_graphics_gpu_n, "opengl", 12),
    Gpu13x(R.string.game_graphics_gpu_n, "opengl", 13),
    Gpu14x(R.string.game_graphics_gpu_n, "opengl", 14),
    Gpu15x(R.string.game_graphics_gpu_n, "opengl", 15),
    Gpu16x(R.string.game_graphics_gpu_n, "opengl", 16),
    Gpu17x(R.string.game_graphics_gpu_n, "opengl", 17),
    Gpu18x(R.string.game_graphics_gpu_n, "opengl", 18),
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
            system == GameSystem.VITA -> Gpu1x
            // Native is 720p already: 2x is 1440p
            system == GameSystem.XBOX360 || system == GameSystem.PS3 -> Gpu1x
            system == GameSystem.PSP -> Gpu3x
            else -> Gpu2x
        }
    }

    fun options(context: Context, system: GameSystem, coreId: String?): Map<String, String> =
        CoreProfiles.of(coreId).scaleOptions(resolve(context, system))

    fun label(context: Context, system: GameSystem): String {
        val name = if (labelRes == R.string.game_graphics_gpu_n) context.getString(labelRes, scale) else context.getString(labelRes)
        if (this == Potato || this == Software) {
            return name
        }
        val native = nativeSize(system) ?: return name
        val scale = resolve(context, system).scale.coerceAtLeast(1)
        return "$name (${native.first * scale}x${native.second * scale})"
    }

    fun sourceScale(context: Context, system: GameSystem, coreId: String?): Int =
        if (CoreProfiles.scales(system, coreId).isEmpty()) 1 else resolve(context, system).scale.coerceAtLeast(1)

    companion object {
        private const val PSP_WIDTH = 480
        private const val PSP_HEIGHT = 272
        private const val N64_WIDTH = 320
        private const val N64_HEIGHT = 240
        private const val PS1_WIDTH = 320
        private const val PS1_HEIGHT = 240
        private const val PS2_WIDTH = 640
        private const val XBOX_WIDTH = 640
        private const val XBOX_HEIGHT = 480
        private const val WIIU_WIDTH = 1280
        private const val WIIU_HEIGHT = 720
        private const val VITA_WIDTH = 960
        private const val VITA_HEIGHT = 544
        private const val PS2_HEIGHT = 448
        private const val NDS_WIDTH = 256
        private const val NDS_HEIGHT = 192
        private const val N3DS_WIDTH = 400
        private const val N3DS_HEIGHT = 240
        private const val DOLPHIN_WIDTH = 640
        private const val DOLPHIN_HEIGHT = 528
        private const val LOW_END_GB = 7.0

        private fun nativeSize(system: GameSystem): Pair<Int, Int>? = when (system) {
            GameSystem.NDS -> NDS_WIDTH to NDS_HEIGHT
            GameSystem.PSP -> PSP_WIDTH to PSP_HEIGHT
            GameSystem.PS2 -> PS2_WIDTH to PS2_HEIGHT
            GameSystem.N3DS -> N3DS_WIDTH to N3DS_HEIGHT
            GameSystem.GC, GameSystem.WII -> DOLPHIN_WIDTH to DOLPHIN_HEIGHT
            GameSystem.N64 -> N64_WIDTH to N64_HEIGHT
            GameSystem.PS1 -> PS1_WIDTH to PS1_HEIGHT
            GameSystem.XBOX -> XBOX_WIDTH to XBOX_HEIGHT
            GameSystem.WIIU, GameSystem.XBOX360, GameSystem.PS3 -> WIIU_WIDTH to WIIU_HEIGHT
            GameSystem.VITA -> VITA_WIDTH to VITA_HEIGHT
            else -> null
        }
    }
}
