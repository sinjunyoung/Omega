package com.sinjunyoung.omega.ui.home

import android.content.Context
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.BiosImporter
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.libretro.LibretroCore
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.coresetting.SettingGroup
import com.sinjunyoung.omega.coresetting.SettingTarget
import com.sinjunyoung.omega.emulation.CoreThread
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.home.HomeSettings
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.StorageAccess
import com.sinjunyoung.omega.platform.PlatformProfiles
import com.sinjunyoung.omega.platform.VitaLayoutCache
import com.sinjunyoung.omega.platform.VideoItem
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.controls.ControlsScreen
import com.sinjunyoung.omega.ui.gpu.GpuDriverScreen
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import com.sinjunyoung.omega.ui.shader.ShaderScreen
import com.sinjunyoung.omega.ui.updates.rememberAppInstaller
import com.sinjunyoung.omega.update.UpdateCenter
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
import java.io.File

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

    data class PlatformBios(val system: GameSystem, val games: List<String>) : GameDialog

    data class RenameCollection(val folderId: String, val name: String) : GameDialog

    data class DeleteCollection(val folderId: String, val name: String) : GameDialog

    data object LibraryFolders : GameDialog

    data object AddNetwork : GameDialog

    data object HiddenGames : GameDialog

    data object Permission : GameDialog

    data object ScraperAccount : GameDialog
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

    /** Set by [GameMenuDialogs], which owns the system pickers. */
    internal var pickRoms: () -> Unit = {}
    internal var pickBios: () -> Unit = {}
    internal var pickFolder: () -> Unit = {}

    fun importRoms() = pickRoms()

    fun addBios() = pickBios()

    fun addFolder() {
        if (StorageAccess.granted(context)) {
            pickFolder()
        } else {
            dialog = GameDialog.Permission
        }
    }

    fun rescan() {
        scope.launch { controller.rescanAll() }
    }

    /** A platform's entries: BIOS (when it needs any), controls, graphics, sound and system settings. */
    fun platformActions(system: GameSystem, games: List<String>, labels: GameMenuLabels, back: (() -> Unit)?): List<MenuAction> = buildList {
        if (PlatformProfiles.of(system).needsBios(controller.arcadeBoards(games))) {
            add(MenuAction(if (BiosCatalog.usesKeys(system)) labels.keys else labels.bios) { dialog = GameDialog.PlatformBios(system, games) })
        }
        add(MenuAction(labels.controls) { controls = ScopeRequest(SettingScope.chainFor(system), null) })
        add(MenuAction(labels.graphics) { dialog = GameDialog.Video(SettingScope.Platform(system), system, null, back) })
        if (coreSettingsFor(SettingScope.Platform(system), system, SettingGroup.Sound).isNotEmpty()) {
            add(MenuAction(labels.sound) { dialog = GameDialog.SystemMenu(SettingScope.Platform(system), system, null, back, SettingGroup.Sound) })
        }
        if (coreSettingsFor(SettingScope.Platform(system), system, SettingGroup.System).isNotEmpty()) {
            add(MenuAction(labels.system) { dialog = GameDialog.SystemMenu(SettingScope.Platform(system), system, null, back) })
        }
    }

    internal fun settingPicked() {
        settingsRevision++
    }

    /** Vita3K's kept layouts removed (VitaLayoutCache), on the core thread and only while no game is loaded. */
    fun clearVitaCache() {
        scope.launch {
            val freed = CoreThread.call { if (LibretroCore.anyLoaded) null else VitaLayoutCache.clear(paths.system) }
            val message = if (freed == null) {
                context.getString(R.string.vita_cache_busy)
            } else {
                context.getString(R.string.vita_cache_cleared, Formatter.formatShortFileSize(context, freed))
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
}

class GameMenuLabels(val controls: String, val graphics: String, val sound: String, val system: String, val save: String, val bios: String, val keys: String)

@Composable
fun gameMenuLabels(): GameMenuLabels = GameMenuLabels(
    controls = stringResource(R.string.controls_title),
    graphics = stringResource(R.string.game_menu_graphics),
    sound = stringResource(R.string.game_menu_sound),
    system = stringResource(R.string.game_menu_system),
    save = stringResource(R.string.home_submenu, stringResource(R.string.backup_menu)),
    bios = stringResource(R.string.home_bios_settings),
    keys = stringResource(R.string.home_keys_settings),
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importDone = stringResource(R.string.home_import_done)
    val importFailed = stringResource(R.string.library_import_failed)
    val biosDone = stringResource(R.string.home_bios_done)
    val biosNone = stringResource(R.string.home_bios_none)
    val keysDone = stringResource(R.string.home_keys_done)
    val romPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = controller.import(uris)
            val message = if (result.failed.isEmpty()) importDone.format(result.imported) else importFailed
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    val biosPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val names = BiosImporter.import(context.contentResolver, uris, host.paths.system)
            val message = when {
                names.isEmpty() -> biosNone
                names.all(BiosCatalog::isKeys) -> keysDone
                else -> biosDone.format(names.joinToString(", "))
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val path = uri?.let(StorageAccess::pathOf) ?: return@rememberLauncherForActivityResult
        scope.launch { controller.addFolder(path) }
    }
    val legacyPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            folderPicker.launch(null)
        }
    }
    SideEffect {
        host.pickRoms = { romPicker.launch(arrayOf("*/*")) }
        host.pickBios = { biosPicker.launch(arrayOf("*/*")) }
        host.pickFolder = { folderPicker.launch(null) }
    }

    SaveBackupDialogs(host.backupUi)
    when (val current = host.dialog) {
        null -> Unit
        is GameDialog.PlatformBios -> {
            val searchDirs = remember(current) { controller.romDirectories(current.system) }
            val files = remember(current) { BiosCatalog.filesFor(current.system, controller.arcadeBoards(current.games)) }
            PlatformBiosDialog(
                system = current.system,
                files = files,
                isPresent = { it.isPresent(host.paths.system, searchDirs) },
                onAdd = { biosPicker.launch(arrayOf("*/*")) },
                onDismiss = { if (host.dialog === current) host.dialog = null },
            )
        }
        is GameDialog.RenameCollection -> TextInputDialog(
            title = stringResource(R.string.home_action_rename),
            initial = current.name,
            onConfirm = { controller.rename(current.folderId, it) },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        is GameDialog.DeleteCollection -> ConfirmDialog(
            title = stringResource(R.string.home_action_delete_collection),
            message = stringResource(R.string.home_delete_collection_message, current.name),
            onConfirm = { controller.deleteCollection(current.folderId) },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        GameDialog.LibraryFolders -> LibraryFoldersDialog(
            folders = controller.folders,
            networks = controller.networks,
            onAdd = {
                host.dialog = null
                host.addFolder()
            },
            onAddNetwork = { host.dialog = GameDialog.AddNetwork },
            onRemove = { scope.launch { controller.removeFolder(it) } },
            onRemoveNetwork = { scope.launch { controller.removeNetwork(it) } },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        GameDialog.AddNetwork -> NetworkShareDialog(
            saved = controller.networks,
            onAdd = { scope.launch { controller.addNetwork(it) } },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        GameDialog.HiddenGames -> {
            val hidden = controller.hiddenRoms()
            if (hidden.isEmpty()) {
                ConfirmDialog(
                    title = stringResource(R.string.home_hidden_restore),
                    message = stringResource(R.string.home_hidden_none),
                    onConfirm = {},
                    onDismiss = { if (host.dialog === current) host.dialog = null },
                )
            } else {
                val all = MenuAction(stringResource(R.string.home_hidden_restore_all, hidden.size)) { scope.launch { controller.unhide(hidden) } }
                ActionMenuDialog(
                    title = stringResource(R.string.home_hidden_restore),
                    actions = listOf(all) + hidden.map { path -> MenuAction(File(path).name) { scope.launch { controller.unhide(listOf(path)) } } },
                    subtitle = stringResource(R.string.home_hidden_hint),
                    onDismiss = { if (host.dialog === current) host.dialog = null },
                )
            }
        }
        GameDialog.ScraperAccount -> ScraperAccountDialog(
            user = controller.scraperUser,
            onSave = { user, password -> controller.updateScraperAccount(user, password) },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
        GameDialog.Permission -> PermissionDialog(
            onAllow = {
                val intent = StorageAccess.settingsIntent(context)
                if (intent != null) {
                    context.startActivity(intent)
                } else {
                    legacyPermission.launch(StorageAccess.legacyPermission)
                }
            },
            onDismiss = { if (host.dialog === current) host.dialog = null },
        )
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
                } + listOfNotNull(
                    // what Vita3K keeps laid out between runs of a game run without installing (VitaLayoutCache)
                    MenuAction(stringResource(R.string.vita_cache_clear)) { host.clearVitaCache() }.takeIf {
                        current.system == GameSystem.VITA && current.group == SettingGroup.System && current.scope is SettingScope.Platform
                    },
                ),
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

/**
 * What runs behind either home screen: the update check and its install prompt, the game DB refresh, thumbnail downloads
 * while the library isn't scanning, and the one-time storage permission prompt.
 */
@Composable
fun HomeServices(host: GameMenuHost, blocked: Boolean) {
    val context = LocalContext.current
    val controller = host.controller
    LaunchedEffect(Unit) {
        UpdateCenter.autoCheck(context)
    }
    LaunchedEffect(Unit) {
        val settings = HomeSettings(context)
        if (!StorageAccess.granted(context) && !settings.storagePrompted) {
            settings.storagePrompted = true
            host.dialog = GameDialog.Permission
        }
    }
    val gamedbRevision = UpdateCenter.gamedbRevision
    val initialGamedbRevision = remember { gamedbRevision }
    LaunchedEffect(gamedbRevision) {
        if (gamedbRevision != initialGamedbRevision) {
            controller.refresh()
        }
    }
    val updateFailure = UpdateCenter.failure
    val updateFailedMessage = stringResource(R.string.update_failed)
    LaunchedEffect(updateFailure) {
        if (updateFailure != null) {
            Toast.makeText(context, updateFailedMessage, Toast.LENGTH_SHORT).show()
            UpdateCenter.failure = null
        }
    }
    DisposableEffect(Unit) {
        ThumbnailManager.active = controller.scan == null
        onDispose { ThumbnailManager.active = false }
    }
    val installApp = rememberAppInstaller()
    val pending = UpdateCenter.pending
    val readyApp = UpdateCenter.readyApp
    if (pending != null && !blocked && !host.screenOpen) {
        val names = buildList {
            if (pending.gamedb != null) add(stringResource(R.string.update_gamedb))
            pending.cores.forEach { add(stringResource(R.string.update_pending_core, it.name)) }
            if (pending.shaders != null) add(stringResource(R.string.update_shaders))
        }
        ConfirmDialog(
            title = stringResource(R.string.update_pending_title),
            message = stringResource(R.string.update_pending_message, names.joinToString(", ")),
            onConfirm = { UpdateCenter.applyPending(context, pending) },
            onDismiss = { UpdateCenter.dismissPending() },
        )
    } else if (readyApp != null && !blocked && !host.screenOpen) {
        ConfirmDialog(
            title = stringResource(R.string.update_ready_title),
            message = stringResource(R.string.update_ready_message, readyApp.release.version),
            onConfirm = { installApp(readyApp) },
            onDismiss = { UpdateCenter.dismissReadyApp() },
        )
    }
}
