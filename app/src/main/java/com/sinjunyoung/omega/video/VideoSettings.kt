package com.sinjunyoung.omega.video

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope

/**
 * One video setting. Each scope (game, platform, global) can hold its own value,
 * and a missing value is inherited: game, then platform, then global, then the default.
 */
sealed class VideoSetting<T : Any>(val id: String) {
    abstract fun encode(value: T): String

    abstract fun decode(raw: String): T?

    abstract fun default(system: GameSystem?): T

    /** Whether [value] makes sense for [system]; a stored value that does not is ignored. */
    open fun isValid(system: GameSystem?, value: T): Boolean = true

    /** Settings that only exist for some platforms cannot be set for all platforms at once. */
    open val allowedInGlobal: Boolean get() = true

    data object Filter : VideoSetting<VideoFilter>("filter") {
        override fun encode(value: VideoFilter) = value.name

        override fun decode(raw: String) = VideoFilter.entries.firstOrNull { it.name == raw }

        override fun default(system: GameSystem?): VideoFilter = when (system) {
            GameSystem.GB, GameSystem.GBC, GameSystem.GBA -> VideoFilter.Lcd
            else -> VideoFilter.Sharp
        }
    }

    data object Scale : VideoSetting<GraphicsMode>("graphics") {
        override fun encode(value: GraphicsMode) = value.name

        override fun decode(raw: String) = GraphicsMode.entries.firstOrNull { it.name == raw }

        override fun default(system: GameSystem?) = GraphicsMode.Auto

        override fun isValid(system: GameSystem?, value: GraphicsMode): Boolean =
            system != null && value in GraphicsMode.choicesFor(system, null)

        override val allowedInGlobal: Boolean get() = false
    }

    data object Renderer : VideoSetting<RendererMode>("renderer") {
        override fun encode(value: RendererMode) = value.name

        override fun decode(raw: String) = RendererMode.entries.firstOrNull { it.name == raw }

        override fun default(system: GameSystem?): RendererMode =
            if (system != null) RendererMode.defaultFor(system) else RendererMode.entries.first()

        override fun isValid(system: GameSystem?, value: RendererMode): Boolean =
            system != null && value in RendererMode.choicesFor(system, null)

        override val allowedInGlobal: Boolean get() = false
    }

    data object Layout : VideoSetting<DsLayout>("ds_layout") {
        override fun encode(value: DsLayout) = value.name

        override fun decode(raw: String) = DsLayout.entries.firstOrNull { it.name == raw }

        override fun default(system: GameSystem?) = DsLayout.TopBottom

        /** Two-screen layouts only exist for NDS and 3DS, so they are never set for everything. */
        override fun isValid(system: GameSystem?, value: DsLayout): Boolean = system?.isDualScreen == true

        override val allowedInGlobal: Boolean get() = false
    }

    /** How a single-screen platform fills the display; two-screen platforms use [Layout]. */
    data object Fit : VideoSetting<ScreenFit>("screen_fit") {
        override fun encode(value: ScreenFit) = value.name

        override fun decode(raw: String) = ScreenFit.entries.firstOrNull { it.name == raw }

        override fun default(system: GameSystem?) = ScreenFit.Original

        override fun isValid(system: GameSystem?, value: ScreenFit): Boolean = system?.isDualScreen != true
    }

    data object DualScreen : VideoSetting<Boolean>("ds_dual_screen") {
        override fun encode(value: Boolean) = value.toString()

        override fun decode(raw: String): Boolean? = raw.toBooleanStrictOrNull()

        override fun default(system: GameSystem?) = false

        override fun isValid(system: GameSystem?, value: Boolean): Boolean = system?.isDualScreen == true

        override val allowedInGlobal: Boolean get() = false
    }

    data object ShowFps : VideoSetting<Boolean>("show_fps") {
        override fun encode(value: Boolean) = value.toString()

        override fun decode(raw: String): Boolean? = raw.toBooleanStrictOrNull()

        override fun default(system: GameSystem?) = false
    }
}

data class ResolvedVideo<T>(val value: T, val level: ScopeLevel, val owner: SettingScope?)

class VideoSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("omega_video", Context.MODE_PRIVATE)

    init {
        if (!preferences.getBoolean(KEY_MIGRATED, false)) {
            migrate(context)
        }
        if (!preferences.getBoolean(KEY_MIGRATED_DUAL, false)) {
            moveDualScreenSettings()
        }
    }

    /** The value stored for exactly this scope, or null when the scope inherits. */
    fun <T : Any> own(scope: SettingScope, setting: VideoSetting<T>): T? {
        if (scope == SettingScope.Global && !setting.allowedInGlobal) {
            return null
        }
        val raw = preferences.getString(key(scope, setting), null) ?: return null
        return setting.decode(raw)?.takeIf { setting.isValid(scope.system, it) }
    }

    fun <T : Any> set(scope: SettingScope, setting: VideoSetting<T>, value: T?) {
        if (scope == SettingScope.Global && !setting.allowedInGlobal) {
            return
        }
        preferences.edit().apply {
            if (value == null) {
                remove(key(scope, setting))
            } else {
                putString(key(scope, setting), setting.encode(value))
            }
        }.apply()
    }

    /** The value that applies to [scope]: its own, or the nearest one it inherits. */
    fun <T : Any> resolve(scope: SettingScope, setting: VideoSetting<T>, system: GameSystem? = scope.system): ResolvedVideo<T> =
        firstIn(chainOf(scope), setting, system)

    /** What [scope] would get if it had no value of its own. */
    fun <T : Any> inherited(scope: SettingScope, setting: VideoSetting<T>, system: GameSystem? = scope.system): ResolvedVideo<T> =
        firstIn(chainOf(scope).drop(1), setting, system)

    private fun <T : Any> firstIn(layers: List<SettingScope>, setting: VideoSetting<T>, system: GameSystem?): ResolvedVideo<T> {
        for (layer in layers) {
            val value = own(layer, setting) ?: continue
            return ResolvedVideo(value, layer.origin, layer)
        }
        return ResolvedVideo(setting.default(system), ScopeLevel.Auto, null)
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun key(scope: SettingScope, setting: VideoSetting<*>): String = "${scope.storageKey}:${setting.id}"

    /**
     * Video settings used to be stored per platform (filter, scale, renderer) or once for
     * everything (layout, second screen, FPS). Carry those values over so nothing is lost.
     */
    private fun migrate(context: Context) {
        val old = context.getSharedPreferences("omega_game", Context.MODE_PRIVATE)
        for (system in GameSystem.entries) {
            val platform = SettingScope.Platform(system)
            old.getString("filter_${system.name}", null)?.let { carry(platform, VideoSetting.Filter, it) }
            val graphics = old.getString("graphics_${system.name}", null)
                ?: if (system == GameSystem.NDS) old.getString("ds_graphics", null) else null
            graphics?.let { carry(platform, VideoSetting.Scale, it) }
            old.getString("renderer_${system.name}", null)?.let { carry(platform, VideoSetting.Renderer, it) }
        }
        old.getString("ds_layout", null)?.let { carry(SettingScope.Global, VideoSetting.Layout, it) }
        if (old.contains("ds_dual_screen")) {
            set(SettingScope.Global, VideoSetting.DualScreen, old.getBoolean("ds_dual_screen", false))
        }
        if (old.contains("show_fps")) {
            set(SettingScope.Global, VideoSetting.ShowFps, old.getBoolean("show_fps", false))
        }
        preferences.edit().putBoolean(KEY_MIGRATED, true).apply()
    }

    /**
     * The two-screen layout and second display used to be saved for everything. They only exist for
     * NDS and 3DS, so the old value moves to those platforms unless they already have their own.
     */
    private fun moveDualScreenSettings() {
        val editor = preferences.edit()
        for (id in listOf(VideoSetting.Layout.id, VideoSetting.DualScreen.id)) {
            val globalKey = "${SettingScope.Global.storageKey}:$id"
            val raw = preferences.getString(globalKey, null) ?: continue
            for (system in GameSystem.entries.filter { it.isDualScreen }) {
                val platformKey = "${SettingScope.Platform(system).storageKey}:$id"
                if (!preferences.contains(platformKey)) {
                    editor.putString(platformKey, raw)
                }
            }
            editor.remove(globalKey)
        }
        editor.putBoolean(KEY_MIGRATED_DUAL, true).apply()
    }

    private fun <T : Any> carry(scope: SettingScope, setting: VideoSetting<T>, raw: String) {
        val value = setting.decode(raw) ?: return
        if (setting.isValid(scope.system, value)) {
            set(scope, setting, value)
        }
    }

    private companion object {
        const val KEY_MIGRATED = "migrated_v1"
        const val KEY_MIGRATED_DUAL = "migrated_dual_v2"
    }
}
