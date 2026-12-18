package com.sinjunyoung.omega.ui.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.MatchKind
import com.sinjunyoung.omega.home.CollectionKind
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.home.HomeItem
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import com.sinjunyoung.omega.ui.common.MenuSwitch
import com.sinjunyoung.omega.ui.theme.ThemeMode
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import com.sinjunyoung.omega.ui.theme.wallpaperInk
import com.sinjunyoung.omega.ui.esde.ThemeDownloaderScreen
import com.sinjunyoung.omega.ui.updates.UpdatesScreen
import com.sinjunyoung.omega.ui.updates.updateTaskLabel
import com.sinjunyoung.omega.update.UpdateCenter
import com.sinjunyoung.omega.update.UpdateTask
import com.sinjunyoung.omega.ui.theme.WallpaperText
import com.sinjunyoung.omega.ui.theme.WallpaperTextStyle
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.storage.UserStorage
import java.io.File
import com.sinjunyoung.omega.ui.common.BusyBar

private enum class HomeMenuSection { Library, Appearance, Theme }

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.Dark -> R.string.theme_dark
    ThemeMode.Light -> R.string.theme_light
}

private sealed interface HomeDialog {
    data class GameMenu(val tile: HomeTile.Game, val folderId: String?) : HomeDialog

    data class FolderMenu(val tile: HomeTile.Folder, val inside: Boolean = false) : HomeDialog

    data class PickFolder(val rom: String) : HomeDialog

    data class NewFolder(val rom: String) : HomeDialog

    data class Rename(val folder: HomeItem.Folder) : HomeDialog

    data object TileSizePicker : HomeDialog
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onPlay: (RomEntry) -> Unit, addSource: String? = null) {
    val context = LocalContext.current
    val controller = remember { HomeController(context) }
    val scope = rememberCoroutineScope()
    val images = remember { TileImages(controller::thumbnailFor, controller::iconFor, controller::boxartFor) }
    val paths = remember { AppPaths(context) }
    val menus = rememberGameMenuHost(controller)
    val coreChoices = menus.coreChoices
    val coreSettingStore = menus.coreSettingStore
    var autoSaveState by remember { mutableStateOf(coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoSaveState)) }
    LaunchedEffect(menus.settingsRevision) { autoSaveState = coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoSaveState) }
    val backupUi = menus.backupUi

    var openFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastPlayed by rememberSaveable { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    var movingKey by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }
    var esdeThemes by remember { mutableStateOf<List<EsdeTheme>>(emptyList()) }
    LaunchedEffect(menuExpanded) {
        if (menuExpanded) {
            esdeThemes = withContext(Dispatchers.IO) { ThemeCatalog.scan(paths.themes) }
        }
    }
    var menuSection by remember { mutableStateOf<HomeMenuSection?>(null) }
    var addExpanded by remember { mutableStateOf(false) }
    var showUpdates by remember { mutableStateOf(false) }
    var showThemeDownloader by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (addSource != null) {
            controller.addFolder(addSource)
        } else {
            controller.load()
        }
    }

    val biosRequired = stringResource(R.string.game_bios_required)

    fun play(rom: String) {
        val entry = controller.roms[rom] ?: return
        if (CoreRegistry.coresFor(entry.system).none { coreChoices.isUsable(it, entry) }) {
            Toast.makeText(context, biosRequired.format(context.getString(entry.system.shortNameRes)), Toast.LENGTH_LONG).show()
            return
        }
        lastPlayed = rom
        controller.played(rom)
        onPlay(entry)
    }

    fun playRandom(candidates: Collection<String>) {
        val available = candidates.filter { controller.roms.containsKey(it) }
        val pool = available.filter { it != lastPlayed }.ifEmpty { available }
        pool.randomOrNull()?.let(::play)
    }

    fun prioritize(keys: List<String>) {
        val visible = keys.flatMap { key ->
            when {
                key.startsWith("g:") -> listOfNotNull(controller.roms[key.removePrefix("g:")])
                key.startsWith("f:") -> controller.folder(key.removePrefix("f:"))?.games?.take(4)?.mapNotNull { controller.roms[it] }.orEmpty()
                else -> emptyList()
            }
        }
        ThumbnailManager.prioritize(visible)
    }

    val newFolderName = stringResource(R.string.home_new_folder_name)
    val tiles = controller.layout.items.map { controller.resolve(it).toTile(controller.roms) }

    BackHandler(enabled = movingKey != null) { movingKey = null }

    val folderOpen = openFolderId != null
    var pullRefreshing by remember { mutableStateOf(false) }
    var returnFocusKey by remember { mutableStateOf<String?>(null) }
    val settingLabels = gameMenuLabels()
    val folderMenuActions: @Composable (HomeItem.Folder, Boolean, HomeDialog?) -> List<MenuAction> = { target, inside, parent ->
        val open = MenuAction(stringResource(R.string.home_action_open)) { openFolderId = target.id }
        val move = MenuAction(stringResource(R.string.home_action_move)) { movingKey = target.key }
        val rename = MenuAction(stringResource(R.string.home_action_rename)) { dialog = HomeDialog.Rename(target) }
        val system = target.system?.let { name -> GameSystem.entries.firstOrNull { it.name == name } }
            ?: target.games.mapNotNull { controller.roms[it]?.system }.distinct().singleOrNull()
        val actions = when {
            inside && target.collection != null -> emptyList()
            target.collection != null -> listOf(open, move)
            target.customCollectionId != null -> listOf(
                open,
                rename,
                move,
                MenuAction(stringResource(R.string.home_action_delete_collection)) { menus.dialog = GameDialog.DeleteCollection(target.id, target.name) },
            )
            else -> buildList {
                add(open)
                if (system != null) {
                    addAll(menus.platformActions(system, target.games, settingLabels, parent?.let { p -> { dialog = p } }))
                }
                add(rename)
                add(move)
            }
        }
        if (inside) actions.filter { it !== open && it !== move } else actions
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.graphicsLayer { alpha = if (folderOpen) 0f else 1f },
            containerColor = wallpaperInk.backdrop,
            topBar = {
                RandomGameBar(enabled = !folderOpen && controller.roms.isNotEmpty(), onRandom = { playRandom(controller.roms.keys) }) {
                TopAppBar(
                    colors = wallpaperBarColors(),
                    title = { Text(stringResource(R.string.app_name), style = WallpaperTextStyle) },
                    actions = {
                        Box {
                            IconButton(onClick = { addExpanded = true }, enabled = !folderOpen) {
                                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.library_add_rom))
                            }
                            DropdownMenu(expanded = addExpanded, onDismissRequest = { addExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_add_folder)) },
                                    onClick = {
                                        addExpanded = false
                                        menus.addFolder()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_add_network)) },
                                    onClick = {
                                        addExpanded = false
                                        menus.dialog = GameDialog.AddNetwork
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_add_files)) },
                                    onClick = {
                                        addExpanded = false
                                        menus.importRoms()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_add_collection)) },
                                    onClick = {
                                        addExpanded = false
                                        menus.dialog = GameDialog.NewCollection(null)
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_add_bios)) },
                                    onClick = {
                                        addExpanded = false
                                        menus.addBios()
                                    },
                                )
                            }
                        }
                        Box {
                            IconButton(
                                onClick = {
                                    menuSection = null
                                    menuExpanded = true
                                },
                                enabled = !folderOpen,
                            ) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.home_settings))
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { if (menuSection != null) menuSection = null else menuExpanded = false },
                            ) {
                                when (menuSection) {
                                    null -> {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.home_submenu, stringResource(R.string.home_menu_library))) },
                                            onClick = {
                                                menuSection = HomeMenuSection.Library
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.controls_title)) },
                                            onClick = {
                                                menuExpanded = false
                                                menus.controls = ScopeRequest(listOf(SettingScope.Global), null)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.game_menu_graphics)) },
                                            onClick = {
                                                menuExpanded = false
                                                menus.dialog = GameDialog.Video(SettingScope.Global, null, null, null)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.home_submenu, stringResource(R.string.home_menu_appearance))) },
                                            onClick = {
                                                menuSection = HomeMenuSection.Appearance
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.home_submenu, stringResource(R.string.home_menu_theme))) },
                                            onClick = {
                                                menuSection = HomeMenuSection.Theme
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.update_title)) },
                                            onClick = {
                                                menuExpanded = false
                                                showUpdates = true
                                            },
                                        )
                                        if (backupUi.signedIn) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.backup_sign_out)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    backupUi.signOut()
                                                },
                                            )
                                        }
                                    }
                                    else -> {
                                        DropdownMenuItem(
                                            text = { Text("‹ " + stringResource(R.string.common_back)) },
                                            onClick = {
                                                menuSection = null
                                            },
                                        )
                                        HorizontalDivider()
                                        when (menuSection) {
                                            HomeMenuSection.Library -> {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_folders_title)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        menus.dialog = GameDialog.LibraryFolders
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_rescan)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        scope.launch { controller.rescanAll() }
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_group_by_system)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        controller.groupBySystem()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_auto_folders)) },
                                                    trailingIcon = { MenuSwitch(controller.autoSystemFolders) },
                                                    onClick = {
                                                        controller.updateAutoSystemFolders(!controller.autoSystemFolders)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_auto_save_state)) },
                                                    trailingIcon = { MenuSwitch(autoSaveState) },
                                                    onClick = {
                                                        autoSaveState = !autoSaveState
                                                        val value = if (autoSaveState) CoreSetting.ON else CoreSetting.OFF
                                                        coreSettingStore.set(SettingScope.Global, CoreSetting.AutoSaveState, value)
                                                        AutoSaveNotice.onChanged(context, CoreSetting.AutoSaveState, value)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_hidden_restore)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        menus.dialog = GameDialog.HiddenGames
                                                    },
                                                )
                                            }
                                            HomeMenuSection.Appearance -> {
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_tile_size)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        dialog = HomeDialog.TileSizePicker
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_thumbs_mobile)) },
                                                    trailingIcon = { MenuSwitch(controller.thumbnailsOnMobile) },
                                                    onClick = {
                                                        controller.updateThumbnailsOnMobile(!controller.thumbnailsOnMobile)
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.home_thumbs_retry)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        controller.retryThumbnails()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.scraper_auto)) },
                                                    trailingIcon = { MenuSwitch(controller.scraperEnabled) },
                                                    onClick = { controller.updateScraperEnabled(!controller.scraperEnabled) },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.scraper_now)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        controller.scrapeNow()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.scraper_retry)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        controller.retryScrapeMisses()
                                                    },
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.scraper_account)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        menus.dialog = GameDialog.ScraperAccount
                                                    },
                                                )
                                                scraperStatus()?.let { status ->
                                                    DropdownMenuItem(text = { Text(status, style = MaterialTheme.typography.bodySmall) }, onClick = {}, enabled = false)
                                                }
                                            }
                                            HomeMenuSection.Theme -> {
                                                ThemeMode.entries.forEach { mode ->
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(mode.labelRes())) },
                                                        trailingIcon = { RadioButton(selected = ThemeSettings.esde == null && ThemeSettings.mode == mode, onClick = null) },
                                                        onClick = { ThemeSettings.update(context, mode) },
                                                    )
                                                }
                                                esdeThemes.forEach { theme ->
                                                    DropdownMenuItem(
                                                        text = { Text(theme.displayName) },
                                                        trailingIcon = { RadioButton(selected = ThemeSettings.esde == theme.id, onClick = null) },
                                                        onClick = {
                                                            menuExpanded = false
                                                            ThemeSettings.useEsde(context, theme.id)
                                                        },
                                                    )
                                                }
                                                if (esdeThemes.isEmpty()) {
                                                    DropdownMenuItem(
                                                        text = { Text(stringResource(R.string.esde_theme_hint, "${UserStorage.FOLDER}/${ThemeCatalog.FOLDER}")) },
                                                        enabled = false,
                                                        onClick = {},
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text(stringResource(R.string.esde_menu_downloader)) },
                                                    onClick = {
                                                        menuExpanded = false
                                                        showThemeDownloader = true
                                                    },
                                                )
                                            }
                                            null -> Unit
                                        }
                                    }
                                }
                            }
                        }
                    },
                )
                }
            },
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                val progress = controller.scan
                if (progress != null) {
                    Text(
                        stringResource(R.string.home_scanning, progress.done, progress.total),
                        style = MaterialTheme.typography.labelLarge.merge(WallpaperTextStyle),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    if (progress.total > 0) {
                        LinearProgressIndicator(
                            progress = { progress.done.toFloat() / progress.total },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        )
                    } else {
                        BusyBar(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
                val updating = UpdateCenter.running?.takeIf { it.task != UpdateTask.Check }
                if (updating != null) {
                    Text(
                        updateTaskLabel(updating),
                        style = MaterialTheme.typography.labelLarge.merge(WallpaperTextStyle),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    val fraction = updating.progress
                    if (fraction != null) {
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    } else {
                        BusyBar(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                    }
                }
                if (movingKey != null) {
                    Text(
                        stringResource(R.string.home_move_hint),
                        style = MaterialTheme.typography.labelLarge.merge(WallpaperTextStyle),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                PullToRefreshBox(
                    isRefreshing = pullRefreshing,
                    onRefresh = {
                        pullRefreshing = true
                        scope.launch {
                            try {
                                controller.rescanAll()
                            } finally {
                                pullRefreshing = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                if (tiles.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        if (progress == null) {
                            Text(
                                stringResource(R.string.library_empty),
                                style = WallpaperTextStyle,
                                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                            )
                        }
                    }
                } else {
                    DraggableGrid(
                        tiles = tiles,
                        allowMerge = true,
                        movingKey = movingKey,
                        onOpen = { tile ->
                            when (tile) {
                                is HomeTile.Game -> play(tile.rom)
                                is HomeTile.Folder -> {
                                    returnFocusKey = null
                                    openFolderId = tile.folder.id
                                }
                            }
                        },
                        onMenu = { tile ->
                            dialog = when (tile) {
                                is HomeTile.Game -> HomeDialog.GameMenu(tile, null)
                                is HomeTile.Folder -> HomeDialog.FolderMenu(tile)
                            }
                        },
                        onDrop = { dragged, target ->
                            when (target) {
                                DropTarget.End -> controller.move(dragged.key, tiles.size)
                                is DropTarget.Reorder -> controller.move(dragged.key, target.index)
                                is DropTarget.Merge -> if (dragged is HomeTile.Game) {
                                    when (val into = target.target) {
                                        is HomeTile.Game -> controller.merge(dragged.rom, into.rom, newFolderName)
                                        is HomeTile.Folder -> controller.addToFolder(dragged.rom, into.folder.id)
                                    }
                                }
                            }
                        },
                        onMoveStep = { tile, delta ->
                            val index = tiles.indexOfFirst { it.key == tile.key }
                            controller.move(tile.key, (index + delta).coerceIn(0, tiles.size - 1))
                        },
                        onMoveDone = { movingKey = null },
                        tileSize = controller.tileSize,
                        images = images,
                        onVisible = ::prioritize,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                        focusEnabled = !folderOpen && !menus.screenOpen && !showUpdates && !showThemeDownloader,
                        focusKey = returnFocusKey ?: lastPlayed?.let { HomeItem.Game.keyOf(it) },
                    )
                }
                }
            }
        }

        val folder = openFolderId?.let { controller.folder(it) }
        if (folder != null) {
            FolderOverlay(
                folder = folder,
                roms = controller.roms,
                tileSize = controller.tileSize,
                images = images,
                onVisible = ::prioritize,
                onClose = {
                    returnFocusKey = folder.key
                    openFolderId = null
                },
                onPlay = ::play,
                onRandom = { playRandom(folder.games) },
                onRename = { if (folder.collection == null) dialog = HomeDialog.Rename(folder) },
                menuActions = folderMenuActions(folder, true, null),
                onMenu = { tile -> dialog = HomeDialog.GameMenu(tile, folder.id) },
                onReorder = { rom, index -> controller.reorderInFolder(folder.id, rom, index) },
                refreshing = pullRefreshing,
                onRefresh = {
                    pullRefreshing = true
                    scope.launch {
                        try {
                            controller.rescanFolder(folder.id)
                        } finally {
                            pullRefreshing = false
                        }
                    }
                },
                focusKey = lastPlayed?.let { HomeItem.Game.keyOf(it) },
            )
        } else if (openFolderId != null && controller.loaded) {
            openFolderId = null
        }

        GameMenuScreens(menus)

        if (showUpdates) {
            UpdatesScreen(onClose = { showUpdates = false })
        }
        if (showThemeDownloader) {
            ThemeDownloaderScreen(themesRoot = paths.themes, onClose = { showThemeDownloader = false })
        }
    }

    HomeServices(menus, blocked = showUpdates || showThemeDownloader)

    GameMenuDialogs(menus)

    when (val current = dialog) {
        null -> Unit
        is HomeDialog.GameMenu -> {
            val tile = current.tile
            val title = tile.entry?.displayTitle ?: File(tile.rom).nameWithoutExtension
            val imported = controller.isImported(tile.rom)
            val playLabel = stringResource(R.string.home_action_play)
            val addLabel = stringResource(R.string.home_add_to_folder)
            val removeLabel = stringResource(R.string.home_action_remove_from_folder)
            val moveLabel = stringResource(R.string.home_action_move)
            val deleteLabel = stringResource(if (imported) R.string.home_action_delete else R.string.home_action_hide)
            val favoriteLabel = stringResource(
                if (controller.marks.isFavorite(tile.rom)) R.string.home_action_unfavorite else R.string.home_action_favorite,
            )
            val renameLabel = stringResource(R.string.home_action_rename)
            val historyRemoveLabel = stringResource(R.string.home_action_remove_history)
            val collectionAddLabel = stringResource(R.string.home_add_to_collection)
            val collectionRemoveLabel = stringResource(R.string.home_action_remove_from_collection)
            val collection = current.folderId?.let { CollectionKind.ofFolderId(it) }
            val customCollection = current.folderId?.takeIf { HomeItem.CustomCollectionItem.idOf(it) != null }
            val actions = mutableListOf(
                MenuAction(playLabel) { play(tile.rom) },
                MenuAction(favoriteLabel) { controller.toggleFavorite(tile.rom) },
                MenuAction(renameLabel) { menus.dialog = GameDialog.RenameGame(tile.rom, title) },
                MenuAction(addLabel) { dialog = HomeDialog.PickFolder(tile.rom) },
                MenuAction(collectionAddLabel) { menus.dialog = GameDialog.PickCollection(tile.rom) },
            )
            val entry = tile.entry
            if (entry != null) {
                actions += menus.settingsActions(entry, title, settingLabels) { dialog = current }
            }
            when {
                customCollection != null -> actions += MenuAction(collectionRemoveLabel) {
                    controller.removeFromCustomCollection(tile.rom, customCollection)
                }
                collection == CollectionKind.HISTORY -> actions += MenuAction(historyRemoveLabel) {
                    controller.removeFromCollection(tile.rom, CollectionKind.HISTORY)
                }
                collection == CollectionKind.FAVORITES || collection == CollectionKind.ALL -> Unit
                current.folderId != null -> actions += MenuAction(removeLabel) { controller.removeFromFolder(tile.rom) }
                else -> actions += MenuAction(moveLabel) { movingKey = tile.key }
            }
            actions += MenuAction(deleteLabel) { menus.dialog = GameDialog.Delete(tile.rom, title, imported) }
            val fileName = listOfNotNull(File(tile.rom).name, tile.entry?.archiveEntry?.substringAfterLast('/')).joinToString(" › ")
            ActionMenuDialog(title, actions, subtitle = matchStatus(tile.entry), fileName = fileName) { if (dialog === current) dialog = null }
        }
        is HomeDialog.FolderMenu -> {
            val target = current.tile.folder
            ActionMenuDialog(target.name, folderMenuActions(target, current.inside, current)) { if (dialog === current) dialog = null }
        }
        is HomeDialog.PickFolder -> {
            val currentFolder = controller.layout.folderOf(current.rom)?.id
            val folders = controller.layout.items
                .filterIsInstance<HomeItem.Folder>()
                .filter { it.id != currentFolder }
                .map { it.id to it.name }
            FolderPickerDialog(
                folders = folders,
                onPick = { controller.addToFolder(current.rom, it) },
                onNewFolder = { dialog = HomeDialog.NewFolder(current.rom) },
                onDismiss = { if (dialog === current) dialog = null },
            )
        }
        is HomeDialog.NewFolder -> TextInputDialog(
            title = stringResource(R.string.home_new_folder),
            initial = newFolderName,
            onConfirm = { controller.newFolderWith(current.rom, it) },
            onDismiss = { if (dialog === current) dialog = null },
        )
        is HomeDialog.Rename -> TextInputDialog(
            title = stringResource(R.string.home_action_rename),
            initial = current.folder.name,
            onConfirm = { controller.rename(current.folder.id, it) },
            onDismiss = { if (dialog === current) dialog = null },
        )
        HomeDialog.TileSizePicker -> TileSizeDialog(
            current = controller.tileSize,
            onPick = controller::updateTileSize,
            onDismiss = { if (dialog === current) dialog = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun wallpaperBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    titleContentColor = WallpaperText,
    actionIconContentColor = WallpaperText,
    navigationIconContentColor = WallpaperText,
)

@Composable
private fun matchStatus(entry: RomEntry?): String? {
    entry ?: return null
    val identification = entry.identification
    return when (identification?.match) {
        MatchKind.CODE -> stringResource(R.string.home_match_code, identification?.code ?: "")
        MatchKind.HEADER -> stringResource(R.string.home_match_header)
        MatchKind.EMBEDDED -> stringResource(R.string.home_match_embedded)
        MatchKind.NAME -> stringResource(R.string.home_match_name)
        MatchKind.SIMILAR_NAME -> stringResource(R.string.home_match_similar_name)
        null -> identification?.code?.let { stringResource(R.string.home_match_missing_code, it) }
            ?: stringResource(R.string.home_match_missing)
    }
}

@Composable
private fun RandomGameBar(enabled: Boolean, onRandom: () -> Unit, bar: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth()) {
        bar()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.align(Alignment.BottomCenter).height(64.dp),
        ) {
            IconButton(onClick = onRandom, enabled = enabled) {
                Icon(
                    painterResource(R.drawable.ic_dice),
                    contentDescription = stringResource(R.string.home_random_game),
                    tint = WallpaperText.copy(alpha = if (enabled) 1f else 0.4f),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderOverlay(
    folder: HomeItem.Folder,
    roms: Map<String, RomEntry>,
    tileSize: com.sinjunyoung.omega.home.TileSize,
    images: TileImages,
    onVisible: (List<String>) -> Unit,
    onClose: () -> Unit,
    onPlay: (String) -> Unit,
    onRandom: () -> Unit,
    onRename: () -> Unit,
    menuActions: List<MenuAction>,
    onMenu: (HomeTile.Game) -> Unit,
    onReorder: (String, Int) -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    focusKey: String?,
) {
    BackHandler(onBack = onClose)
    val tiles = remember(folder.games, roms) { folder.games.map { HomeTile.Game(it, roms[it]) } }
    var menuExpanded by remember { mutableStateOf(false) }
    Surface(modifier = Modifier.fillMaxSize(), color = wallpaperInk.scrim) {
        Column(modifier = Modifier.fillMaxSize()) {
            RandomGameBar(enabled = tiles.any { it.entry != null }, onRandom = onRandom) {
            TopAppBar(
                colors = wallpaperBarColors(),
                title = {
                    Text(folder.name, style = WallpaperTextStyle, modifier = Modifier.clickable(onClick = onRename))
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    if (menuActions.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.home_folder_menu))
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                menuActions.forEach { action ->
                                    DropdownMenuItem(
                                        text = { Text(action.label) },
                                        onClick = {
                                            menuExpanded = false
                                            action.onClick()
                                        },
                                    )
                                }
                            }
                        }
                    }
                },
            )
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxSize(),
            ) {
            DraggableGrid(
                tiles = tiles,
                allowMerge = false,
                movingKey = null,
                onOpen = { tile -> if (tile is HomeTile.Game) onPlay(tile.rom) },
                onMenu = { tile -> if (tile is HomeTile.Game) onMenu(tile) },
                showSystem = folder.collection != null || folder.customCollectionId != null,
                onDrop = { dragged, target ->
                    if (dragged is HomeTile.Game) {
                        when (target) {
                            DropTarget.End -> onReorder(dragged.rom, tiles.size)
                            is DropTarget.Reorder -> onReorder(dragged.rom, target.index)
                            is DropTarget.Merge -> Unit
                        }
                    }
                },
                onMoveStep = { _, _ -> },
                onMoveDone = {},
                tileSize = tileSize,
                images = images,
                onVisible = onVisible,
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                focusKey = focusKey?.takeIf { key -> tiles.any { it.key == key } } ?: tiles.firstOrNull()?.key,
            )
            }
        }
    }
}
