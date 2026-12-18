package com.sinjunyoung.omega.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.platform.PlatformProfiles
import com.sinjunyoung.omega.platform.VideoItem
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.common.scopeLabel
import com.sinjunyoung.omega.ui.game.filterLabel
import com.sinjunyoung.omega.ui.home.MenuAction
import com.sinjunyoung.omega.video.ResolvedVideo
import com.sinjunyoung.omega.video.VideoSetting
import com.sinjunyoung.omega.video.VideoSettingsStore

// The video menu is opened from the whole-app menu, a platform or a game. Where it was opened decides
// where its values are saved: everything, that platform or that game. A value that is not set there
// is inherited: game, then platform, then everything.

private val GLOBAL_ITEMS = listOf(VideoItem.Filter, VideoItem.Shader, VideoItem.Fit, VideoItem.ShowFps)

fun videoItemsFor(scope: SettingScope, system: GameSystem?): List<VideoItem> =
    if (scope == SettingScope.Global || system == null) GLOBAL_ITEMS else PlatformProfiles.of(system).videoItems(null)

/** The scopes the shader and GPU driver screens show as tabs, the most specific first. */
fun scopeChain(scope: SettingScope): List<SettingScope> = when (scope) {
    SettingScope.Global -> listOf(SettingScope.Global)
    is SettingScope.Platform -> listOf(scope, SettingScope.Global)
    is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
}

@Composable
fun videoItemTitle(item: VideoItem): String = stringResource(
    when (item) {
        VideoItem.Scale -> R.string.game_menu_scale
        VideoItem.Renderer -> R.string.game_menu_renderer
        VideoItem.Filter -> R.string.game_menu_filter
        VideoItem.Shader -> R.string.game_menu_shader
        VideoItem.GpuDriver -> R.string.gpu_title
        VideoItem.Layout, VideoItem.Fit -> R.string.game_menu_layout
        VideoItem.DualScreen -> R.string.game_menu_dual_screen
        VideoItem.ShowFps -> R.string.game_menu_show_fps
    },
)

/** One line of the video menu: the setting and the value that applies here, with where it comes from. */
@Composable
fun videoMenuLabel(store: VideoSettingsStore, scope: SettingScope, system: GameSystem?, item: VideoItem): String {
    val context = LocalContext.current
    val title = videoItemTitle(item)
    val value: String? = when (item) {
        VideoItem.Filter -> store.resolve(scope, VideoSetting.Filter, system).let { filterLabel(it.value) + source(it) }
        VideoItem.Scale -> if (system != null) {
            store.resolve(scope, VideoSetting.Scale, system).let { it.value.label(context, system) + source(it) }
        } else {
            null
        }
        VideoItem.Renderer -> store.resolve(scope, VideoSetting.Renderer, system).let { stringResource(it.value.labelRes) + source(it) }
        VideoItem.Layout -> store.resolve(scope, VideoSetting.Layout, system).let { stringResource(it.value.labelRes) + source(it) }
        VideoItem.Fit -> store.resolve(scope, VideoSetting.Fit, system).let { stringResource(it.value.labelRes) + source(it) }
        VideoItem.DualScreen -> store.resolve(scope, VideoSetting.DualScreen, system).let { onOff(it.value) + source(it) }
        VideoItem.ShowFps -> store.resolve(scope, VideoSetting.ShowFps, system).let { onOff(it.value) + source(it) }
        VideoItem.Shader, VideoItem.GpuDriver -> null
    }
    return if (value == null) title else "$title: $value"
}

/** The choices for one setting. Picking one saves it for [scope]; [onDone] runs after saving. */
@Composable
fun videoChoiceActions(
    store: VideoSettingsStore,
    scope: SettingScope,
    system: GameSystem?,
    item: VideoItem,
    onDone: () -> Unit,
): List<MenuAction> {
    val context = LocalContext.current
    return when (item) {
        VideoItem.Filter -> choiceActions(store, scope, system, VideoSetting.Filter, VideoFilter.entries.toList(), onDone) { filterLabel(it) }
        VideoItem.Scale -> if (system != null) {
            choiceActions(store, scope, system, VideoSetting.Scale, GraphicsMode.choicesFor(system, null), onDone) { it.label(context, system) }
        } else {
            emptyList()
        }
        VideoItem.Renderer -> if (system != null) {
            choiceActions(store, scope, system, VideoSetting.Renderer, RendererMode.choicesFor(system, null), onDone) { stringResource(it.labelRes) }
        } else {
            emptyList()
        }
        VideoItem.Layout -> choiceActions(store, scope, system, VideoSetting.Layout, DsLayout.entries.toList(), onDone) { stringResource(it.labelRes) }
        VideoItem.Fit -> choiceActions(store, scope, system, VideoSetting.Fit, ScreenFit.entries.toList(), onDone) { stringResource(it.labelRes) }
        VideoItem.DualScreen -> choiceActions(store, scope, system, VideoSetting.DualScreen, listOf(true, false), onDone) { onOff(it) }
        VideoItem.ShowFps -> choiceActions(store, scope, system, VideoSetting.ShowFps, listOf(true, false), onDone) { onOff(it) }
        VideoItem.Shader, VideoItem.GpuDriver -> emptyList()
    }
}

@Composable
private fun <T : Any> choiceActions(
    store: VideoSettingsStore,
    scope: SettingScope,
    system: GameSystem?,
    setting: VideoSetting<T>,
    options: List<T>,
    onDone: () -> Unit,
    label: @Composable (T) -> String,
): List<MenuAction> {
    val own = store.own(scope, setting)
    val inherited = store.inherited(scope, setting, system)
    return buildList {
        if (scope != SettingScope.Global) {
            add(
                MenuAction(mark(own == null) + stringResource(R.string.video_inherit_from, owner(inherited), label(inherited.value))) {
                    store.set(scope, setting, null)
                    onDone()
                },
            )
        }
        for (option in options) {
            add(
                MenuAction(mark(own == option) + label(option)) {
                    store.set(scope, setting, option)
                    onDone()
                },
            )
        }
    }
}

internal fun mark(selected: Boolean): String = if (selected) "✓ " else "    "

@Composable
private fun onOff(value: Boolean): String = stringResource(if (value) R.string.video_on else R.string.video_off)

@Composable
internal fun owner(resolved: ResolvedVideo<*>): String {
    val owner = resolved.owner
    return if (owner != null) scopeLabel(owner) else stringResource(R.string.video_default)
}

@Composable
internal fun source(resolved: ResolvedVideo<*>): String = " · " + owner(resolved)
