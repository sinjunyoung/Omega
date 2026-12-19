package com.sinjunyoung.omega.ui.esde

import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.esde.CarouselType
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.SystemKind
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.esde.TransitionAnimation
import com.sinjunyoung.omega.home.CollectionKind
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.home.HomeItem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.ui.common.BusyCircle
import com.sinjunyoung.omega.ui.game.ImmersiveMode
import com.sinjunyoung.omega.ui.home.ActionMenuDialog
import com.sinjunyoung.omega.ui.home.GameDialog
import com.sinjunyoung.omega.ui.home.GameMenuDialogs
import com.sinjunyoung.omega.ui.home.GameMenuScreens
import com.sinjunyoung.omega.ui.home.HomeServices
import com.sinjunyoung.omega.ui.home.MenuAction
import com.sinjunyoung.omega.ui.home.gameMenuLabels
import com.sinjunyoung.omega.ui.home.rememberGameMenuHost
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import com.sinjunyoung.omega.ui.updates.UpdatesScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private sealed interface ThemeLookup {
    data object Loading : ThemeLookup
    data object Missing : ThemeLookup
    class Found(val theme: EsdeTheme) : ThemeLookup
}

@Composable
fun EsdeHome(onPlay: (RomEntry) -> Unit) {
    // ES-DE themes cover the whole screen and draw their own status and help (systemstatus, clock, helpsystem), so the
    // system bars are hidden as in a game; a swipe shows them for a moment.
    ImmersiveMode()
    val context = LocalContext.current
    val paths = remember { AppPaths(context) }
    val controller = remember { HomeController(context) }
    val menus = rememberGameMenuHost(controller)
    val assets = remember { EsdeAssets() }
    val gameData = remember(controller) { EsdeGameData(context, controller) }
    val themeId = ThemeSettings.esde ?: return
    val choices = ThemeSettings.esdeChoices
    var menu by remember { mutableStateOf(false) }
    var gameMenu by remember { mutableStateOf<Pair<EsdeSystem, RomEntry>?>(null) }
    var systemMenu by remember { mutableStateOf<EsdeSystem?>(null) }
    var showUpdates by remember { mutableStateOf(false) }
    var showThemeDownloader by remember { mutableStateOf(false) }
    var refocus by remember { mutableIntStateOf(0) }
    var systemCursor by rememberSaveable { mutableIntStateOf(0) }
    var openSystem by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedGame by rememberSaveable { mutableStateOf<String?>(null) }
    // The column the stage's views are at (moved by quick system selects) and whether the startup transition has played.
    var stageColumn by rememberSaveable { mutableIntStateOf(0) }
    var startupDone by rememberSaveable { mutableStateOf(false) }
    val lastGames = remember { HashMap<String, String>() }
    val gamesFormat = stringResource(R.string.esde_game_count)
    val favoritesFormat = stringResource(R.string.esde_favorite_count)
    val biosRequired = stringResource(R.string.game_bios_required)
    val menuLabels = gameMenuLabels()
    val gamelistFailed = stringResource(R.string.esde_gamelist_failed)
    // The system view couldn't be built from the theme: a message in its place rather than the app closing at every start.
    var themeFailed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        EsdeStartup.mark("ES-DE home shown")
        controller.load()
    }

    val revision = ThemeSettings.esdeRevision
    val lookup by produceState<ThemeLookup>(ThemeLookup.Loading, themeId, revision) {
        value = themeLoad("theme lookup") {
            withContext(Dispatchers.IO) {
                EsdeStartup.timed("theme lookup") { ThemeCatalog.find(paths.themes, themeId)?.let { ThemeLookup.Found(it) } ?: ThemeLookup.Missing }
            }
        } ?: ThemeLookup.Missing
        EsdeStartup.mark("theme found")
    }
    val builtins by produceState<java.io.File?>(null) { value = withContext(Dispatchers.IO) { EsdeBuiltins.directory(context) } }
    val theme = (lookup as? ThemeLookup.Found)?.theme
    val systems = remember(controller.roms, controller.marks, theme) {
        EsdeSystems.build(context, theme, controller.roms, controller.marks)
    }

    fun launch(entry: RomEntry) {
        if (!gameData.canLaunch(entry)) {
            Toast.makeText(context, biosRequired.format(context.getString(entry.system.shortNameRes)), Toast.LENGTH_LONG).show()
            return
        }
        NavigationSounds.play(NavSound.LAUNCH)
        controller.played(entry.key)
        onPlay(entry)
    }

    fun openGamelist(system: EsdeSystem) {
        openSystem = system.id
        selectedGame = lastGames[system.id]
        systemCursor = systems.indexOf(system).coerceAtLeast(0)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val screen = EsdeScreen(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val locale = Locale.getDefault().let { "${it.language}_${it.country}" }
        val cache = remember(theme, choices, screen, revision) { theme?.let { EsdeThemeCache(it, choices, screen, locale, paths.userRoot, java.io.File(context.cacheDir, "esde-themes")) } }
        LaunchedEffect(cache, systems) {
            val current = cache ?: return@LaunchedEffect
            if (systems.isEmpty()) {
                return@LaunchedEffect
            }
            themeLoad("navigation sounds") {
                withContext(Dispatchers.IO) {
                    // ViewController::preload: the first system theme with an `all` view gives the sounds for every view.
                    val soundTheme = systems.firstNotNullOfOrNull { system -> current.data(system).takeIf { it.hasView("all") } }
                    NavigationSounds.load(context, NavigationSounds.themePaths(soundTheme), NavigationSounds.VOLUME)
                }
            }
        }
        val systemView by produceState<SystemViewData?>(null, cache, systems) {
            while (!controller.loaded) {
                delay(16)
            }
            EsdeStartup.mark("library loaded (${systems.size} systems)")
            val current = cache ?: return@produceState
            if (systems.isEmpty()) {
                value = null
                return@produceState
            }
            SystemViewLoader.reuse(value, current, systems)?.let { return@produceState }
            themeFailed = false
            value = themeLoad("system view") {
                withContext(Dispatchers.IO) {
                    EsdeStartup.mark("system view load started")
                    SystemViewLoader.load(
                        current, systems, screen, assets, GameCountText({ gamesFormat.format(it) }, { favoritesFormat.format(it) }),
                        firstPage = systemCursor.coerceIn(0, systems.size - 1),
                    )
                }
            }
            themeFailed = value == null
        }
        LaunchedEffect(systemView) {
            val data = systemView ?: return@LaunchedEffect
            themeLoad("system view images") { withContext(Dispatchers.IO) { SystemViewLoader.decodeRest(data, systemCursor, assets) } }
        }
        val gamelistSystem = openSystem?.let { id -> systems.firstOrNull { it.id == id } }
        LaunchedEffect(openSystem, gamelistSystem == null, controller.loaded) {
            if (openSystem != null && gamelistSystem == null && controller.loaded && systems.isNotEmpty()) {
                openSystem = null
            }
        }
        val gamelist by produceState<GamelistViewData?>(null, cache, gamelistSystem, builtins) {
            val current = cache ?: return@produceState
            val system = gamelistSystem ?: return@produceState
            val directory = builtins ?: return@produceState
            value = themeLoad("gamelist of ${system.id}") {
                withContext(Dispatchers.IO) { GamelistViewLoader.load(system, current.data(system), screen, assets, directory) }
            }
            if (value == null) {
                // Back to the system view, which the stage would otherwise wait in place of for good.
                Toast.makeText(context, gamelistFailed, Toast.LENGTH_LONG).show()
                openSystem = null
            }
        }

        val shownGamelist = gamelist?.takeIf { it.system.id == openSystem }
        // ViewController's stage: the gamelist being opened once it's loaded (the view shown so far stays meanwhile), else
        // the system view.
        val stageKey = when {
            openSystem != null -> shownGamelist?.let { "gamelist:${it.system.id}" }
            systemView != null -> "system"
            else -> null
        }
        val stageGamelist = if (openSystem != null) shownGamelist else null
        val stageTarget = remember(stageKey, stageColumn, stageGamelist) {
            stageKey?.let { StageView(it, stageColumn, if (stageGamelist != null) StageView.GAMELIST_ROW else StageView.SYSTEM_ROW, stageGamelist) }
        }
        CompositionLocalProvider(LocalEsdeRefocus provides refocus) {
            when {
                lookup == ThemeLookup.Loading -> Busy()
                lookup == ThemeLookup.Missing -> EsdeMessage(stringResource(R.string.esde_theme_missing)) { menu = true }
                controller.loaded && systems.isEmpty() -> EsdeMessage(stringResource(R.string.esde_no_games)) { menu = true }
                themeFailed -> EsdeMessage(stringResource(R.string.esde_theme_failed)) { menu = true }
                else -> EsdeStage(
                    target = stageTarget,
                    screen = screen,
                    animationFor = { kind ->
                        systemView?.let { SystemViewLoader.transition(it.cache.theme.capabilities, it.transitionName, kind) } ?: TransitionAnimation.INSTANT
                    },
                    startupOffset = { view ->
                        when {
                            !view.isSystem -> Offset(0f, 1f)
                            // A horizontal carousel comes up from below, a vertical one in from the left.
                            systemView?.carousel?.type.let { it == CarouselType.HORIZONTAL || it == CarouselType.HORIZONTAL_WHEEL } -> Offset(0f, -1f)
                            else -> Offset(1f, 0f)
                        }
                    },
                    startup = !startupDone,
                    onShown = { startupDone = true },
                    placeholder = { Busy() },
                ) { view ->
                    val shown = view.gamelist
                    if (shown != null) {
                        EsdeGamelistView(
                            data = shown,
                            screen = screen,
                            assets = assets,
                            gameData = gameData,
                            favorites = controller.marks.favorites.toSet(),
                            initialGame = selectedGame,
                            onCursor = { entry ->
                                selectedGame = entry.key
                                lastGames[shown.system.id] = entry.key
                            },
                            onLaunch = ::launch,
                            onBack = {
                                NavigationSounds.play(NavSound.BACK)
                                systemCursor = systems.indexOfFirst { it.id == openSystem }.coerceAtLeast(0)
                                openSystem = null
                            },
                            onFavorite = { entry ->
                                NavigationSounds.play(NavSound.FAVORITE)
                                controller.toggleFavorite(entry.key)
                            },
                            onGameMenu = { entry -> gameMenu = shown.system to entry },
                            onMenu = { menu = true },
                            onSystem = { direction ->
                                val index = systems.indexOfFirst { it.id == openSystem }
                                if (index >= 0 && systems.size > 1) {
                                    NavigationSounds.play(NavSound.QUICKSYSSELECT)
                                    stageColumn += direction
                                    openGamelist(systems[Math.floorMod(index + direction, systems.size)])
                                }
                            },
                            builtins = builtins,
                        )
                    } else {
                        systemView?.let { data ->
                            EsdeSystemView(
                                data = data,
                                screen = screen,
                                assets = assets,
                                gameData = gameData,
                                favorites = controller.marks.favorites.toSet(),
                                plays = controller.plays,
                                initialCursor = systemCursor,
                                onCursor = { systemCursor = it },
                                onOpen = { page ->
                                    NavigationSounds.play(NavSound.SELECT)
                                    openGamelist(page.system)
                                },
                                onSystemMenu = { page -> if (page.system.kind != SystemKind.AUTO_COLLECTION) systemMenu = page.system },
                                onMenu = { menu = true },
                                builtins = builtins,
                            )
                        }
                    }
                }
            }
        }
        GameMenuScreens(menus)
        if (showUpdates) {
            UpdatesScreen(
                onClose = {
                    showUpdates = false
                    refocus++
                },
            )
        }
        if (showThemeDownloader) {
            ThemeDownloaderScreen(
                themesRoot = paths.themes,
                onClose = {
                    showThemeDownloader = false
                    refocus++
                },
            )
        }
    }

    gameMenu?.let { (system, entry) ->
        EsdeGameMenu(
            system = system,
            entry = entry,
            controller = controller,
            onPlay = { launch(entry) },
            onSubmenu = { dialog -> menus.dialog = dialog },
            settings = { title, back -> menus.settingsActions(entry, title, menuLabels, back) },
            onPlatform = systems.firstOrNull { it.gameSystem == entry.system }?.let { platform -> { systemMenu = platform } },
            reopen = { gameMenu = system to entry },
            onDismiss = { gameMenu = null },
        )
    }
    systemMenu?.let { system ->
        EsdePlatformMenu(
            system = system,
            actions = { back ->
                system.gameSystem?.let { platform -> menus.platformActions(platform, system.games.map { it.key }, menuLabels, back) }.orEmpty()
            },
            onRename = { folderId -> menus.dialog = GameDialog.RenameCollection(folderId, system.name) },
            onDelete = { folderId -> menus.dialog = GameDialog.DeleteCollection(folderId, system.name) },
            reopen = { systemMenu = system },
            onDismiss = { systemMenu = null },
        )
    }
    GameMenuDialogs(menus)
    HomeServices(menus, blocked = showUpdates || showThemeDownloader)

    if (menu) {
        EsdeMenu(host = menus, onUpdates = { showUpdates = true }, onThemeDownloader = { showThemeDownloader = true }, onReopen = { menu = true }, onDismiss = { menu = false })
    }
}

/** A system's menu: a game system's BIOS and settings, or a custom collection's rename and delete. */
@Composable
private fun EsdePlatformMenu(
    system: EsdeSystem,
    actions: (() -> Unit) -> List<MenuAction>,
    onRename: (String) -> Unit,
    onDelete: (String) -> Unit,
    reopen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val list = if (system.kind == SystemKind.CUSTOM_COLLECTION) {
        val folderId = HomeItem.CustomCollectionItem.folderIdOf(system.id.removePrefix("custom:"))
        listOf(
            MenuAction(stringResource(R.string.home_action_rename)) { onRename(folderId) },
            MenuAction(stringResource(R.string.home_action_delete_collection)) { onDelete(folderId) },
        )
    } else {
        actions(reopen)
    }
    ActionMenuDialog(system.fullName, list, onDismiss = onDismiss)
}

@Composable
private fun EsdeGameMenu(
    system: EsdeSystem,
    entry: RomEntry,
    controller: HomeController,
    onPlay: () -> Unit,
    onSubmenu: (GameDialog) -> Unit,
    settings: (String, () -> Unit) -> List<MenuAction>,
    onPlatform: (() -> Unit)?,
    reopen: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = entry.displayTitle
    val imported = controller.isImported(entry.key)
    val favorite = controller.marks.isFavorite(entry.key)
    val actions = mutableListOf(
        MenuAction(stringResource(R.string.home_action_play), onPlay),
        MenuAction(stringResource(if (favorite) R.string.home_action_unfavorite else R.string.home_action_favorite)) { controller.toggleFavorite(entry.key) },
        MenuAction(stringResource(R.string.home_action_rename)) { onSubmenu(GameDialog.RenameGame(entry.key, title)) },
        MenuAction(stringResource(R.string.home_add_to_collection)) { onSubmenu(GameDialog.PickCollection(entry.key)) },
    )
    actions += settings(title, reopen)
    if (onPlatform != null) {
        actions += MenuAction(stringResource(R.string.esde_platform_settings, stringResource(entry.system.shortNameRes)), onPlatform)
    }
    val customCollection = system.id.removePrefix("custom:").takeIf { system.kind == SystemKind.CUSTOM_COLLECTION }
    if (customCollection != null) {
        val folderId = HomeItem.CustomCollectionItem.folderIdOf(customCollection)
        actions += MenuAction(stringResource(R.string.home_action_remove_from_collection)) { controller.removeFromCustomCollection(entry.key, folderId) }
    } else if (system.id == "auto:${EsdeSystems.RECENT}") {
        actions += MenuAction(stringResource(R.string.home_action_remove_history)) { controller.removeFromCollection(entry.key, CollectionKind.HISTORY) }
    }
    actions += MenuAction(stringResource(if (imported) R.string.home_action_delete else R.string.home_action_hide)) {
        onSubmenu(GameDialog.Delete(entry.key, title, imported))
    }
    val fileName = listOfNotNull(entry.file.name, entry.archiveEntry?.substringAfterLast('/')).joinToString(" › ")
    ActionMenuDialog(title, actions, fileName = fileName, onDismiss = onDismiss)
}

/**
 * [block], or null when it fails: a theme's files can fail to load in ways no check foresees (a file that can't be read,
 * an image too large to decode), and an exception here would close the app at every start, the theme being kept.
 */
private suspend fun <T> themeLoad(what: String, block: suspend () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Log.e("OmegaTheme", "ES-DE $what failed", e)
    null
}

@Composable
private fun Busy() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BusyCircle() }
}

@Composable
private fun EsdeMessage(text: String, onMenu: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && (event.key == Key.ButtonStart || event.key == Key.Menu || event.key == Key.ButtonA || event.key == Key.Enter)) {
                    onMenu()
                    true
                } else {
                    false
                }
            }
            .focusable()
            .pointerInput(Unit) { detectTapGestures(onTap = { onMenu() }, onLongPress = { onMenu() }) },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
    }
}
