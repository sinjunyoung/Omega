package com.sinjunyoung.omega.ui.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.backup.BackupMode
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.coresetting.SettingGroup
import com.sinjunyoung.omega.coresetting.SettingTarget
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.platform.VideoItem
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.controls.ControlsScreen
import com.sinjunyoung.omega.ui.gpu.GpuDriverScreen
import com.sinjunyoung.omega.ui.shader.ShaderScreen
import com.sinjunyoung.omega.ui.video.coreSettingChoiceActions
import com.sinjunyoung.omega.ui.video.coreSettingMenuLabel
import com.sinjunyoung.omega.ui.video.scopeChain
import com.sinjunyoung.omega.ui.video.videoChoiceActions
import com.sinjunyoung.omega.ui.video.videoItemTitle
import com.sinjunyoung.omega.ui.video.videoItemsFor
import com.sinjunyoung.omega.ui.video.videoMenuLabel
import com.sinjunyoung.omega.video.VideoSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class ScopeRequest(val scopes: List<SettingScope>, val title: String?)

/** The game and platform menus that both home screens open: settings, saves, renaming, collections and deleting. */
sealed interface GameDialog {
    data class Video(val scope: SettingScope, val system: GameSystem?, val title: String?, val back: (() -> Unit)?) : GameDialog

    data class VideoChoice(val video: Video, val item: VideoItem) : GameDialog

    data class SystemMenu(
        val scope: SettingScope,
        val system: GameSystem,
        val title: String?,
        val back: (() -> Unit)?,
        val group: SettingGroup = SettingGroup.System,
    ) : GameDialog

    data class CoreSettingChoice(val parent: GameDialog, val scope: SettingScope, val system: GameSystem?, val setting: CoreSetting, val subtitle: Int) : GameDialog

    data class GameSave(val rom: RomEntry, val title: String, val back: (() -> Unit)?) : GameDialog

    data class RenameGame(val rom: String, val title: String) : GameDialog

    data class PickCollection(val rom: String) : GameDialog

    data class NewCollection(val rom: String?) : GameDialog

    data class Delete(val rom: String, val title: String, val imported: Boolean) : GameDialog
}

class GameMenuHost(private val context: Context, private val scope: CoroutineScope, val controller: HomeController) {
    val paths = AppPaths(context)
    val coreChoices = CoreChoices(context, paths)
    val coreSettingStore = CoreSettingsStore(context)
    val backupUi = SaveBackupUi(context, scope)

    var dialog by mutableStateOf<GameDialog?>(null)
    var controls by mutableStateOf<ScopeRequest?>(null)
    var shaders by mutableStateOf<ScopeRequest?>(null)
    var gpu by mutableStateOf<ScopeRequest?>(null)

    /** Bumped whenever a core setting is picked, so screens showing one of them can read it again. */
    var settingsRevision by mutableIntStateOf(0)
        private set

    val screenOpen: Boolean get() = controls != null || shaders != null || gpu != null

    fun coreIdFor(scope: SettingScope, system: GameSystem?): String? {
        system ?: return null
        return when (scope) {
            is SettingScope.Game -> controller.roms[scope.romKey]?.let { coreChoices.resolve(it) }?.id
            else -> coreChoices.systemDefault(system)?.id
        }
    }

    fun coreSettingsFor(scope: SettingScope, system: GameSystem?, group: SettingGroup): List<CoreSetting> {
        system ?: return emptyList()
        val rom = (scope as? SettingScope.Game)?.let { controller.roms[it.romKey] }
        val target = SettingTarget(system, coreIdFor(scope, system), game = rom != null, board = rom?.let(controller::arcadeBoard))
        return CoreSetting.available(target, group)
    }

    fun settingEnvFor(scope: SettingScope, system: GameSystem?): SettingEnv? {
        system ?: return null
        val rom = (scope as? SettingScope.Game)?.let { controller.roms[it.romKey] }
        return SettingEnv(context, system, rom, coreChoices, paths.system)
    }

    /** The settings entries of a game's menu: controls, graphics, sound and system (when the core has any) and saves. */
    fun settingsActions(entry: RomEntry, title: String, labels: GameMenuLabels, back: () -> Unit): List<MenuAction> = buildList {
        add(MenuAction(labels.controls) { controls = ScopeRequest(SettingScope.chainFor(entry), title) })
        add(MenuAction(labels.graphics) { dialog = GameDialog.Video(SettingScope.Game(entry.system, entry.key), entry.system, title, back) })
        val gameScope = SettingScope.Game(entry.system, entry.key)
        if (coreSettingsFor(gameScope, entry.system, SettingGroup.Sound).isNotEmpty()) {
            add(MenuAction(labels.sound) { dialog = GameDialog.SystemMenu(gameScope, entry.system, title, back, SettingGroup.Sound) })
        }
        if (coreSettingsFor(gameScope, entry.system, SettingGroup.System).isNotEmpty()) {
            add(MenuAction(labels.system) { dialog = GameDialog.SystemMenu(gameScope, entry.system, title, back) })
        }
        add(MenuAction(labels.save) { dialog = GameDialog.GameSave(entry, title, back) })
    }

    fun delete(rom: String) {
        scope.launch { controller.delete(rom) }
    }

    internal fun settingPicked() {
        settingsRevision++
    }
}

class GameMenuLabels(val controls: String, val graphics: String, val sound: String, val system: String, val save: String)

@Composable
fun gameMenuLabels(): GameMenuLabels = GameMenuLabels(
    controls = stringResource(R.string.controls_title),
    graphics = stringResource(R.string.game_menu_graphics),
    sound = stringResource(R.string.game_menu_sound),
    system = stringResource(R.string.game_menu_system),
    save = stringResource(R.string.home_submenu, stringResource(R.string.backup_menu)),
)

@Composable
fun rememberGameMenuHost(controller: HomeController): GameMenuHost {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(controller) { GameMenuHost(context, scope, controller) }
}

@Composable
fun GameMenuDialogs(host: GameMenuHost) {
    val controller = host.controller
    SaveBackupDialogs(host.backupUi)
    when (val current = host.dialog) {
        null -> Unit
        is GameDialog.RenameGame -> TextInputDialog(
            title = stringResource(R.string.home_rename_game),
            initial = current.title,
            onConfirm = { controller.retitle(current.rom, it) },
            onDismiss = { if (host.dialog === current) host.dialog = null },
            onReset = { controller.retitle(current.rom, null) },
        )
        is GameDialog.Delete -> ConfirmDialog(
            title = stringResource(if (current.imported) R.string.home_delete_title else R.string.home_hide_title),
            message = stringResource(if (current.imported) R.string.home_delete_message else R.string.home_hide_message, current.title),
            onConfirm = { host.delete(current.rom) },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        is GameDialog.PickCollection -> {
            val actions = listOf(
                MenuAction(stringResource(R.string.home_new_collection)) { host.dialog = GameDialog.NewCollection(current.rom) },
            ) + controller.customCollections()
                .filter { current.rom !in it.games }
                .map { folder -> MenuAction(folder.name) { controller.addToFolder(current.rom, folder.id) } }
            ActionMenuDialog(stringResource(R.string.home_add_to_collection), actions) { if (host.dialog === current) host.dialog = null }
        }
        is GameDialog.NewCollection -> TextInputDialog(
            title = stringResource(R.string.home_new_collection),
            initial = stringResource(R.string.home_new_collection_name),
            onConfirm = { name ->
                val folderId = controller.createCollection(name)
                current.rom?.let { controller.addToFolder(it, folderId) }
            },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        is GameDialog.Video -> {
            val context = LocalContext.current
            val videoStore = remember { VideoSettingsStore(context) }
            ActionMenuDialog(
                title = current.title ?: current.system?.let { stringResource(it.shortNameRes) } ?: stringResource(R.string.game_menu_graphics),
                actions = videoItemsFor(current.scope, current.system, host.coreIdFor(current.scope, current.system)).map { item ->
                    MenuAction(videoMenuLabel(videoStore, current.scope, current.system, item)) {
                        when (item) {
                            VideoItem.Shader -> host.shaders = ScopeRequest(scopeChain(current.scope), current.title)
                            VideoItem.GpuDriver -> host.gpu = ScopeRequest(scopeChain(current.scope), current.title)
                            else -> host.dialog = GameDialog.VideoChoice(current, item)
                        }
                    }
                } + host.coreSettingsFor(current.scope, current.system, SettingGroup.Graphics).map { setting ->
                    MenuAction(coreSettingMenuLabel(host.coreSettingStore, current.scope, setting, host.settingEnvFor(current.scope, current.system))) {
                        host.dialog = GameDialog.CoreSettingChoice(current, current.scope, current.system, setting, R.string.game_menu_graphics)
                    }
                },
                subtitle = stringResource(R.string.game_menu_graphics),
                onBack = current.back?.let { back ->
                    {
                        host.dialog = null
                        back()
                    }
                },
                onDismiss = { if (host.dialog === current) host.dialog = null },
            )
        }
        is GameDialog.SystemMenu -> {
            val subtitleRes = if (current.group == SettingGroup.Sound) R.string.game_menu_sound else R.string.game_menu_system
            ActionMenuDialog(
                title = current.title ?: stringResource(current.system.shortNameRes),
                actions = host.coreSettingsFor(current.scope, current.system, current.group).map { setting ->
                    MenuAction(coreSettingMenuLabel(host.coreSettingStore, current.scope, setting, host.settingEnvFor(current.scope, current.system))) {
                        host.dialog = GameDialog.CoreSettingChoice(current, current.scope, current.system, setting, subtitleRes)
                    }
                },
                subtitle = stringResource(subtitleRes),
                onBack = current.back?.let { back ->
                    {
                        host.dialog = null
                        back()
                    }
                },
                onDismiss = { if (host.dialog === current) host.dialog = null },
            )
        }
        is GameDialog.CoreSettingChoice -> ActionMenuDialog(
            title = stringResource(current.setting.titleRes),
            actions = coreSettingChoiceActions(host.coreSettingStore, current.scope, current.setting, host.settingEnvFor(current.scope, current.system)) {
                host.settingPicked()
                host.dialog = current.parent
            },
            subtitle = stringResource(current.subtitle),
            onBack = { host.dialog = current.parent },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        is GameDialog.VideoChoice -> {
            val context = LocalContext.current
            val videoStore = remember { VideoSettingsStore(context) }
            ActionMenuDialog(
                title = videoItemTitle(current.item),
                actions = videoChoiceActions(
                    videoStore,
                    current.video.scope,
                    current.video.system,
                    host.coreIdFor(current.video.scope, current.video.system),
                    current.item,
                ) { host.dialog = current.video },
                subtitle = stringResource(R.string.game_menu_graphics),
                onBack = { host.dialog = current.video },
                onDismiss = { if (host.dialog === current) host.dialog = null },
            )
        }
        is GameDialog.GameSave -> ActionMenuDialog(
            title = current.title,
            actions = listOf(
                MenuAction(stringResource(R.string.backup_upload_save)) { host.backupUi.backup(current.rom, BackupMode.Save) },
                MenuAction(stringResource(R.string.backup_upload_state)) { host.backupUi.backup(current.rom, BackupMode.State) },
                MenuAction(stringResource(R.string.backup_restore_save)) { host.backupUi.chooseRestore(current.rom, current.title, BackupMode.Save) },
                MenuAction(stringResource(R.string.backup_restore_state)) { host.backupUi.chooseRestore(current.rom, current.title, BackupMode.State) },
            ),
            subtitle = stringResource(R.string.backup_menu_hint),
            onBack = current.back?.let { back ->
                {
                    host.dialog = null
                    back()
                }
            },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
    }
}

/** The full-screen settings a menu can open: controls, shaders and GPU drivers. */
@Composable
fun GameMenuScreens(host: GameMenuHost) {
    host.controls?.let { request ->
        ControlsScreen(scopes = request.scopes, gameTitle = request.title, onClose = { host.controls = null })
    }
    host.shaders?.let { request ->
        ShaderScreen(scopes = request.scopes, gameTitle = request.title, live = null, onClose = { host.shaders = null })
    }
    host.gpu?.let { request ->
        GpuDriverScreen(scopes = request.scopes, gameTitle = request.title, currentInfo = null, inGame = false, onClose = { host.gpu = null })
    }
}
