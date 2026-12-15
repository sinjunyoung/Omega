package com.sinjunyoung.omega.game

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.FastForwardSpeed

class GameSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_game", Context.MODE_PRIVATE)

    fun filterFor(system: GameSystem): VideoFilter {
        val stored = preferences.getString(filterKey(system), null)
        return VideoFilter.entries.firstOrNull { it.name == stored } ?: defaultFilter(system)
    }

    fun setFilter(system: GameSystem, filter: VideoFilter) {
        preferences.edit().putString(filterKey(system), filter.name).apply()
    }

    var dsLayout: DsLayout
        get() = DsLayout.entries.firstOrNull { it.name == preferences.getString(KEY_DS_LAYOUT, null) } ?: DsLayout.TopBottom
        set(value) {
            preferences.edit().putString(KEY_DS_LAYOUT, value.name).apply()
        }

    fun graphicsFor(system: GameSystem): GraphicsMode {
        val stored = preferences.getString(graphicsKey(system), null)
            ?: if (system == GameSystem.NDS) preferences.getString(KEY_DS_GRAPHICS, null) else null
        return GraphicsMode.entries.firstOrNull { it.name == stored && it in GraphicsMode.choicesFor(system, null) } ?: GraphicsMode.Auto
    }

    fun rendererFor(system: GameSystem): RendererMode {
        val stored = preferences.getString(rendererKey(system), null)
        return RendererMode.entries.firstOrNull { it.name == stored } ?: RendererMode.defaultFor(system)
    }

    fun setRenderer(system: GameSystem, mode: RendererMode) {
        preferences.edit().putString(rendererKey(system), mode.name).apply()
    }

    fun setGraphics(system: GameSystem, mode: GraphicsMode) {
        preferences.edit().putString(graphicsKey(system), mode.name).apply()
    }

    var autoLoadState: Boolean
        get() = preferences.getBoolean(KEY_AUTO_LOAD_STATE, false)
        set(value) {
            preferences.edit().putBoolean(KEY_AUTO_LOAD_STATE, value).apply()
        }

    var showFps: Boolean
        get() = preferences.getBoolean(KEY_SHOW_FPS, false)
        set(value) {
            preferences.edit().putBoolean(KEY_SHOW_FPS, value).apply()
        }

    var dsDualScreen: Boolean
        get() = preferences.getBoolean(KEY_DS_DUAL_SCREEN, false)
        set(value) {
            preferences.edit().putBoolean(KEY_DS_DUAL_SCREEN, value).apply()
        }

    var fastForwardSpeed: FastForwardSpeed
        get() = FastForwardSpeed.entries.firstOrNull { it.name == preferences.getString(KEY_FAST_FORWARD, null) } ?: FastForwardSpeed.Double
        set(value) {
            preferences.edit().putString(KEY_FAST_FORWARD, value.name).apply()
        }

    private fun filterKey(system: GameSystem): String = "filter_${system.name}"

    private fun graphicsKey(system: GameSystem): String = "graphics_${system.name}"

    private fun rendererKey(system: GameSystem): String = "renderer_${system.name}"

    private fun defaultFilter(system: GameSystem): VideoFilter = when (system) {
        GameSystem.GB, GameSystem.GBC, GameSystem.GBA -> VideoFilter.Lcd
        else -> VideoFilter.Sharp
    }

    private companion object {
        const val KEY_AUTO_LOAD_STATE = "auto_load_state"
        const val KEY_FAST_FORWARD = "fast_forward_speed"
        const val KEY_DS_LAYOUT = "ds_layout"
        const val KEY_DS_GRAPHICS = "ds_graphics"
        const val KEY_DS_DUAL_SCREEN = "ds_dual_screen"
        const val KEY_SHOW_FPS = "show_fps"
    }
}
