package com.sinjunyoung.omega.ui.esde

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.home.ActionMenuDialog
import com.sinjunyoung.omega.ui.home.GameDialog
import com.sinjunyoung.omega.ui.home.GameMenuHost
import com.sinjunyoung.omega.ui.home.MenuAction
import com.sinjunyoung.omega.ui.home.ScopeRequest
import com.sinjunyoung.omega.ui.theme.ThemeMode
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class EsdeMenuPage { Main, Add, Library, Boxart, Theme, Themes, Variants, ColorSchemes }

/**
 * The whole-app menu of the ES-DE home, opened with Start or a long press outside the list: what the light and dark home
 * screens keep in their + and ⋮ menus, with the theme's own choices under Theme.
 */
@Composable
fun EsdeMenu(host: GameMenuHost, onUpdates: () -> Unit, onReopen: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val controller = host.controller
    val paths = host.paths
    var page by remember { mutableStateOf(EsdeMenuPage.Main) }
    val themes by produceState<List<EsdeTheme>>(emptyList()) {
        value = withContext(Dispatchers.IO) { ThemeCatalog.scan(paths.themes) }
    }
    val current = themes.firstOrNull { it.id == ThemeSettings.esde }
    val choices = ThemeSettings.esdeChoices
    val language = Locale.getDefault().let { "${it.language}_${it.country}" }
    val variants = current?.capabilities?.variants?.filter { it.selectable }.orEmpty()
    val schemes = current?.capabilities?.colorSchemes.orEmpty()
    val variant = variants.firstOrNull { it.name == choices.variant } ?: variants.firstOrNull()
    val scheme = schemes.firstOrNull { it.name == choices.colorScheme } ?: schemes.firstOrNull()
    val submenu: @Composable (Int) -> String = { stringResource(R.string.home_submenu, stringResource(it)) }
    val themeTitle = stringResource(R.string.esde_menu_title)
    val dark = stringResource(R.string.theme_dark)
    val light = stringResource(R.string.theme_light)
    val themeLabel = stringResource(R.string.esde_menu_theme)
    val soundsLabel = stringResource(R.string.esde_menu_navigation_sounds)
    val clockLabel = stringResource(R.string.esde_menu_clock)
    val helpLabel = stringResource(R.string.esde_menu_help_prompts)
    val variantLabel = variant?.let { stringResource(R.string.esde_menu_variant, label(it.labels, it.name, language)) }
    val schemeLabel = scheme?.let { stringResource(R.string.esde_menu_color_scheme, label(it.labels, it.name, language)) }
    val checkFormat = stringResource(R.string.esde_selected)
    val selected: (String, Boolean) -> String = { text, on -> if (on) checkFormat.format(text) else text }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(closing) {
        if (closing) {
            onDismiss()
        }
    }
    val close = { closing = true }
    fun open(target: EsdeMenuPage) {
        closing = false
        page = target
    }
    val back = { open(EsdeMenuPage.Main) }

    when (page) {
        EsdeMenuPage.Main -> ActionMenuDialog(
            title = stringResource(R.string.home_settings),
            actions = buildList {
                add(MenuAction(submenu(R.string.esde_menu_add)) { open(EsdeMenuPage.Add) })
                add(MenuAction(submenu(R.string.home_menu_library)) { open(EsdeMenuPage.Library) })
                add(MenuAction(stringResource(R.string.controls_title)) { host.controls = ScopeRequest(listOf(SettingScope.Global), null) })
                add(MenuAction(stringResource(R.string.game_menu_graphics)) { host.dialog = GameDialog.Video(SettingScope.Global, null, null, onReopen) })
                add(MenuAction(submenu(R.string.home_menu_boxart)) { open(EsdeMenuPage.Boxart) })
                add(MenuAction(submenu(R.string.esde_menu_title)) { open(EsdeMenuPage.Theme) })
                add(MenuAction(stringResource(R.string.update_title), onUpdates))
                if (host.backupUi.signedIn) {
                    add(MenuAction(stringResource(R.string.backup_sign_out)) { host.backupUi.signOut() })
                }
            },
            onDismiss = close,
        )
        EsdeMenuPage.Add -> ActionMenuDialog(
            title = stringResource(R.string.esde_menu_add),
            actions = listOf(
                MenuAction(stringResource(R.string.home_add_folder)) { host.addFolder() },
                MenuAction(stringResource(R.string.home_add_network)) { host.dialog = GameDialog.AddNetwork },
                MenuAction(stringResource(R.string.home_add_files)) { host.importRoms() },
                MenuAction(stringResource(R.string.home_add_collection)) { host.dialog = GameDialog.NewCollection(null) },
                MenuAction(stringResource(R.string.home_add_bios)) { host.addBios() },
            ),
            onBack = back,
            onDismiss = close,
        )
        EsdeMenuPage.Library -> {
            val autoLoad = host.coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoLoadState)
            ActionMenuDialog(
                title = stringResource(R.string.home_menu_library),
                actions = listOf(
                    MenuAction(stringResource(R.string.home_folders_title)) { host.dialog = GameDialog.LibraryFolders },
                    MenuAction(stringResource(R.string.home_rescan)) { host.rescan() },
                    MenuAction(selected(stringResource(R.string.home_auto_load_state), autoLoad)) {
                        host.coreSettingStore.set(SettingScope.Global, CoreSetting.AutoLoadState, if (autoLoad) CoreSetting.OFF else CoreSetting.ON)
                        open(EsdeMenuPage.Library)
                    },
                    MenuAction(stringResource(R.string.home_hidden_restore)) { host.dialog = GameDialog.HiddenGames },
                ),
                onBack = back,
                onDismiss = close,
            )
        }
        EsdeMenuPage.Boxart -> ActionMenuDialog(
            title = stringResource(R.string.home_menu_boxart),
            actions = listOf(
                MenuAction(selected(stringResource(R.string.home_thumbs_mobile), controller.thumbnailsOnMobile)) {
                    controller.updateThumbnailsOnMobile(!controller.thumbnailsOnMobile)
                    open(EsdeMenuPage.Boxart)
                },
                MenuAction(stringResource(R.string.home_thumbs_retry)) { controller.retryThumbnails() },
            ),
            onBack = back,
            onDismiss = close,
        )
        EsdeMenuPage.Theme -> ActionMenuDialog(
            title = themeTitle,
            subtitle = current?.displayName,
            actions = buildList {
                add(MenuAction(themeLabel) { open(EsdeMenuPage.Themes) })
                if (variantLabel != null && variants.size > 1) add(MenuAction(variantLabel) { open(EsdeMenuPage.Variants) })
                if (schemeLabel != null && schemes.size > 1) add(MenuAction(schemeLabel) { open(EsdeMenuPage.ColorSchemes) })
                add(
                    MenuAction(selected(soundsLabel, ThemeSettings.navigationSounds)) {
                        ThemeSettings.updateNavigationSounds(context, !ThemeSettings.navigationSounds)
                        open(EsdeMenuPage.Theme)
                    },
                )
                add(
                    MenuAction(selected(clockLabel, ThemeSettings.esdeClock)) {
                        ThemeSettings.updateClock(context, !ThemeSettings.esdeClock)
                        open(EsdeMenuPage.Theme)
                    },
                )
                add(
                    MenuAction(selected(helpLabel, ThemeSettings.esdeHelpPrompts)) {
                        ThemeSettings.updateHelpPrompts(context, !ThemeSettings.esdeHelpPrompts)
                        open(EsdeMenuPage.Theme)
                    },
                )
            },
            onBack = back,
            onDismiss = close,
        )
        EsdeMenuPage.Themes -> {
            val actions = buildList {
                add(MenuAction(dark) { ThemeSettings.update(context, ThemeMode.Dark) })
                add(MenuAction(light) { ThemeSettings.update(context, ThemeMode.Light) })
                themes.forEach { theme ->
                    add(MenuAction(selected(theme.displayName, theme.id == ThemeSettings.esde)) { ThemeSettings.useEsde(context, theme.id) })
                }
            }
            ActionMenuDialog(title = themeLabel, actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
        EsdeMenuPage.Variants -> {
            val actions = variants.map { option ->
                MenuAction(selected(label(option.labels, option.name, language), option.name == variant?.name)) {
                    ThemeSettings.updateChoices(context, choices.copy(variant = option.name))
                }
            }
            ActionMenuDialog(title = variantLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
        EsdeMenuPage.ColorSchemes -> {
            val actions = schemes.map { option ->
                MenuAction(selected(label(option.labels, option.name, language), option.name == scheme?.name)) {
                    ThemeSettings.updateChoices(context, choices.copy(colorScheme = option.name))
                }
            }
            ActionMenuDialog(title = schemeLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
    }
}

private fun label(labels: List<Pair<String, String>>, name: String, language: String): String =
    labels.firstOrNull { it.first == language }?.second
        ?: labels.firstOrNull { it.first.take(2) == language.take(2) }?.second
        ?: labels.firstOrNull { it.first == "en_US" }?.second
        ?: name
