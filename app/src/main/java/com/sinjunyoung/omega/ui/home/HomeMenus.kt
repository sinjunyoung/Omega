package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.storage.UserStorage
import com.sinjunyoung.omega.ui.common.MenuSwitch
import com.sinjunyoung.omega.ui.theme.ThemeMode
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// The home screen's top bar menus: adding games and sources, and the settings

private enum class HomeMenuSection { Library, Appearance, Theme }

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.Dark -> R.string.theme_dark
    ThemeMode.Light -> R.string.theme_light
}

/** The + menu: a folder, a network folder, files, a collection, BIOS files. */
@Composable
internal fun HomeAddMenu(enabled: Boolean, menus: GameMenuHost) {
    var addExpanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { addExpanded = true }, enabled = enabled) {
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
}

/** The ⋮ menu: library, controls, video, appearance, theme, updates, backup. */
@Composable
internal fun HomeSettingsMenu(
    enabled: Boolean,
    controller: HomeController,
    menus: GameMenuHost,
    onTileSize: () -> Unit,
    onUpdates: () -> Unit,
    onThemeDownloader: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val paths = remember { AppPaths(context) }
    val coreSettingStore = menus.coreSettingStore
    val backupUi = menus.backupUi
    var autoSaveState by remember { mutableStateOf(coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoSaveState)) }
    LaunchedEffect(menus.settingsRevision) { autoSaveState = coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoSaveState) }
    var menuExpanded by remember { mutableStateOf(false) }
    var menuSection by remember { mutableStateOf<HomeMenuSection?>(null) }
    var esdeThemes by remember { mutableStateOf<List<EsdeTheme>>(emptyList()) }
    LaunchedEffect(menuExpanded) {
        if (menuExpanded) {
            esdeThemes = withContext(Dispatchers.IO) { ThemeCatalog.scan(paths.themes) }
        }
    }
    Box {
        IconButton(
            onClick = {
                menuSection = null
                menuExpanded = true
            },
            enabled = enabled,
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
                            onUpdates()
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
                                    onTileSize()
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
                                    onThemeDownloader()
                                },
                            )
                        }
                        null -> Unit
                    }
                }
            }
        }
    }
}
