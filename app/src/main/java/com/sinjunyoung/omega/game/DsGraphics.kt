package com.sinjunyoung.omega.game

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.StringRes
import com.sinjunyoung.omega.R

enum class DsGraphics(@StringRes val labelRes: Int, val renderer: String?, val scale: Int, val potato: Boolean = false) {
    Auto(R.string.game_ds_graphics_auto, null, 0),
    Potato(R.string.game_ds_graphics_potato, "opengl", 1, potato = true),
    Gpu1x(R.string.game_ds_graphics_gpu_1x, "opengl", 1),
    Gpu2x(R.string.game_ds_graphics_gpu_2x, "opengl", 2),
    Gpu3x(R.string.game_ds_graphics_gpu_3x, "opengl", 3),
    Gpu4x(R.string.game_ds_graphics_gpu_4x, "opengl", 4),
    Software(R.string.game_ds_graphics_software, "software", 1),
    ;

    fun resolve(context: Context): DsGraphics {
        if (this != Auto) {
            return this
        }
        val manager = context.getSystemService(ActivityManager::class.java) ?: return Gpu1x
        val memory = ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
        val gigabytes = memory.totalMem / (1024.0 * 1024.0 * 1024.0)
        return when {
            manager.isLowRamDevice || gigabytes < LOW_END_GB -> Gpu1x
            else -> Gpu2x
        }
    }

    fun options(context: Context): Map<String, String> {
        val resolved = resolve(context)
        return mapOf(
            RENDERER_KEY to (resolved.renderer ?: "opengl"),
            SCALE_KEY to resolved.scale.coerceAtLeast(1).toString(),
            POTATO_KEY to if (resolved.potato) "enabled" else "disabled",
        )
    }

    companion object {
        const val RENDERER_KEY = "omega_melonds_renderer"
        const val SCALE_KEY = "omega_melonds_scale"
        const val POTATO_KEY = "omega_melonds_potato"
        private const val LOW_END_GB = 7.0
    }
}
