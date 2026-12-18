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
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.esde.EsdeSpec
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ThemeCapabilities
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.home.ActionMenuDialog
import com.sinjunyoung.omega.ui.home.GameDialog
import com.sinjunyoung.omega.ui.home.GameMenuHost
import com.sinjunyoung.omega.ui.home.MenuAction
import com.sinjunyoung.omega.ui.home.ScopeRequest
import com.sinjunyoung.omega.ui.home.scraperStatus
import com.sinjunyoung.omega.ui.theme.ThemeMode
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class EsdeMenuPage { Main, Add, Library, Boxart, Scraper, Theme, Themes, Variants, ColorSchemes, FontSizes, AspectRatios, Languages, Transitions }

/**
 * The whole-app menu of the ES-DE home, opened with Start or a long press outside the list: what the light and dark home
 * screens keep in their + and ⋮ menus, with the theme's own choices under Theme.
 */
@Composable
fun EsdeMenu(host: GameMenuHost, onUpdates: () -> Unit, onThemeDownloader: () -> Unit, onReopen: () -> Unit, onDismiss: () -> Unit) {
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
    // GuiMenu's theme font size, aspect ratio, language and transitions: what the theme declares, the first one (or
    // automatic) when the setting isn't one of them.
    val capabilities = current?.capabilities
    val fontSizes = capabilities?.fontSizes.orEmpty()
    val fontSize = choices.fontSize.takeIf { it in fontSizes } ?: fontSizes.firstOrNull()
    val aspectRatios = capabilities?.aspectRatios.orEmpty()
    val aspectRatio = choices.aspectRatio.takeIf { it in aspectRatios } ?: aspectRatios.firstOrNull()
    val languages = capabilities?.languages.orEmpty()
    val themeLanguage = choices.language.takeIf { it in languages } ?: languages.firstOrNull()
    val transitionOptions = transitionOptions(capabilities, language)
    val transitions = transitionOptions.firstOrNull { it.first == choices.transitions } ?: transitionOptions.first()
    val fontSizeMenuLabel = fontSize?.let { stringResource(R.string.esde_menu_font_size, fontSizeLabel(it)) }
    val aspectRatioMenuLabel = aspectRatio?.let { stringResource(R.string.esde_menu_aspect_ratio, aspectRatioLabel(it)) }
    val languageMenuLabel = themeLanguage?.let { stringResource(R.string.esde_menu_language, languageLabel(it)) }
    val transitionsMenuLabel = stringResource(R.string.esde_menu_transitions, transitionsLabel(transitions.second))
    val fontSizeNames = fontSizes.map { fontSizeLabel(it) }
    val aspectRatioNames = aspectRatios.map { aspectRatioLabel(it) }
    val languageNames = languages.map { languageLabel(it) }
    val transitionsNames = transitionOptions.map { transitionsLabel(it.second) }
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
                add(MenuAction(submenu(R.string.scraper_menu)) { open(EsdeMenuPage.Scraper) })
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
            val autoSave = host.coreSettingStore.isOn(SettingScope.Global, CoreSetting.AutoSaveState)
            ActionMenuDialog(
                title = stringResource(R.string.home_menu_library),
                actions = listOf(
                    MenuAction(stringResource(R.string.home_folders_title)) { host.dialog = GameDialog.LibraryFolders },
                    MenuAction(stringResource(R.string.home_rescan)) { host.rescan() },
                    MenuAction(selected(stringResource(R.string.home_auto_save_state), autoSave)) {
                        val value = if (autoSave) CoreSetting.OFF else CoreSetting.ON
                        host.coreSettingStore.set(SettingScope.Global, CoreSetting.AutoSaveState, value)
                        AutoSaveNotice.onChanged(context, CoreSetting.AutoSaveState, value)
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
        EsdeMenuPage.Scraper -> ActionMenuDialog(
            title = stringResource(R.string.scraper_menu),
            subtitle = scraperStatus(),
            actions = listOf(
                MenuAction(selected(stringResource(R.string.scraper_auto), controller.scraperEnabled)) {
                    controller.updateScraperEnabled(!controller.scraperEnabled)
                    open(EsdeMenuPage.Scraper)
                },
                MenuAction(stringResource(R.string.scraper_now)) {
                    controller.scrapeNow()
                    open(EsdeMenuPage.Scraper)
                },
                MenuAction(stringResource(R.string.scraper_retry)) {
                    controller.retryScrapeMisses()
                    open(EsdeMenuPage.Scraper)
                },
                MenuAction("${stringResource(R.string.scraper_account)}: ${controller.scraperUser.ifEmpty { stringResource(R.string.scraper_account_none) }}") {
                    host.dialog = GameDialog.ScraperAccount
                },
            ),
            onBack = back,
            onDismiss = close,
        )
        EsdeMenuPage.Theme -> ActionMenuDialog(
            title = themeTitle,
            subtitle = current?.displayName,
            actions = buildList {
                add(MenuAction(themeLabel) { open(EsdeMenuPage.Themes) })
                add(MenuAction(stringResource(R.string.esde_menu_downloader), onThemeDownloader))
                if (variantLabel != null && variants.size > 1) add(MenuAction(variantLabel) { open(EsdeMenuPage.Variants) })
                if (schemeLabel != null && schemes.size > 1) add(MenuAction(schemeLabel) { open(EsdeMenuPage.ColorSchemes) })
                if (fontSizeMenuLabel != null && fontSizes.size > 1) add(MenuAction(fontSizeMenuLabel) { open(EsdeMenuPage.FontSizes) })
                if (aspectRatioMenuLabel != null) add(MenuAction(aspectRatioMenuLabel) { open(EsdeMenuPage.AspectRatios) })
                if (languageMenuLabel != null) add(MenuAction(languageMenuLabel) { open(EsdeMenuPage.Languages) })
                if (current != null && transitionOptions.size > 1) add(MenuAction(transitionsMenuLabel) { open(EsdeMenuPage.Transitions) })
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
        EsdeMenuPage.FontSizes -> {
            val actions = fontSizes.mapIndexed { index, option ->
                MenuAction(selected(fontSizeNames[index], option == fontSize)) {
                    ThemeSettings.updateChoices(context, choices.copy(fontSize = option))
                }
            }
            ActionMenuDialog(title = fontSizeMenuLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
        EsdeMenuPage.AspectRatios -> {
            val actions = aspectRatios.mapIndexed { index, option ->
                MenuAction(selected(aspectRatioNames[index], option == aspectRatio)) {
                    ThemeSettings.updateChoices(context, choices.copy(aspectRatio = option))
                }
            }
            ActionMenuDialog(title = aspectRatioMenuLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
        EsdeMenuPage.Languages -> {
            val actions = languages.mapIndexed { index, option ->
                MenuAction(selected(languageNames[index], option == themeLanguage)) {
                    ThemeSettings.updateChoices(context, choices.copy(language = option))
                }
            }
            ActionMenuDialog(title = languageMenuLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
        EsdeMenuPage.Transitions -> {
            val actions = transitionOptions.mapIndexed { index, option ->
                MenuAction(selected(transitionsNames[index], option.first == transitions.first)) {
                    ThemeSettings.updateChoices(context, choices.copy(transitions = option.first))
                }
            }
            ActionMenuDialog(title = transitionsMenuLabel, actions = actions, onBack = { open(EsdeMenuPage.Theme) }, onDismiss = close)
        }
    }
}

/** How a transitions entry is named: automatic, a theme profile (its label, else numbered), or a built-in one. */
private sealed interface TransitionsLabel {
    data object Automatic : TransitionsLabel
    class Named(val text: String) : TransitionsLabel
    class Profile(val number: Int?) : TransitionsLabel
    class Builtin(val name: String) : TransitionsLabel
}

/**
 * GuiMenu's themeTransitionsFunc: automatic, the theme's selectable profiles (a lone one unnumbered), then the built-in
 * instant, slide and fade unless the theme suppresses them.
 */
private fun transitionOptions(capabilities: ThemeCapabilities?, language: String): List<Pair<String, TransitionsLabel>> = buildList {
    add("automatic" to TransitionsLabel.Automatic)
    val profiles = capabilities?.transitions.orEmpty()
    profiles.forEachIndexed { index, profile ->
        if (!profile.selectable) {
            return@forEachIndexed
        }
        val text = label(profile.labels, "", language)
        val name = when {
            text.isNotEmpty() -> TransitionsLabel.Named(text)
            profiles.size == 1 -> TransitionsLabel.Profile(null)
            else -> TransitionsLabel.Profile(index + 1)
        }
        add(profile.name to name)
    }
    for (builtin in EsdeSpec.transitionAnimations) {
        if (builtin !in capabilities?.suppressedTransitionProfiles.orEmpty()) {
            add(builtin to TransitionsLabel.Builtin(builtin))
        }
    }
}

@Composable
private fun transitionsLabel(label: TransitionsLabel): String = when (label) {
    TransitionsLabel.Automatic -> stringResource(R.string.esde_option_automatic)
    is TransitionsLabel.Named -> label.text
    is TransitionsLabel.Profile -> label.number?.let { stringResource(R.string.esde_transitions_profile_n, it) } ?: stringResource(R.string.esde_transitions_profile)
    is TransitionsLabel.Builtin -> when (label.name) {
        "builtin-slide" -> stringResource(R.string.esde_transitions_slide)
        "builtin-fade" -> stringResource(R.string.esde_transitions_fade)
        else -> stringResource(R.string.esde_transitions_instant)
    }
}

@Composable
private fun fontSizeLabel(value: String): String = when (value) {
    "medium" -> stringResource(R.string.esde_font_medium)
    "large" -> stringResource(R.string.esde_font_large)
    "small" -> stringResource(R.string.esde_font_small)
    "x-large" -> stringResource(R.string.esde_font_x_large)
    "x-small" -> stringResource(R.string.esde_font_x_small)
    else -> value
}

/** ThemeData's aspect ratio labels ("16:9 vertical"); automatic picks the one closest to the screen. */
@Composable
private fun aspectRatioLabel(value: String): String = when {
    value == "automatic" -> stringResource(R.string.esde_option_automatic)
    value.endsWith("_vertical") -> stringResource(R.string.esde_aspect_vertical, value.removeSuffix("_vertical"))
    else -> value
}

/** A theme language by its name in the app's language ("한국어 (대한민국)"); automatic follows the device. */
@Composable
private fun languageLabel(value: String): String =
    if (value == "automatic") {
        stringResource(R.string.esde_option_automatic)
    } else {
        Locale.forLanguageTag(value.replace('_', '-')).let { it.getDisplayName(Locale.getDefault()) }
    }

private fun label(labels: List<Pair<String, String>>, name: String, language: String): String =
    labels.firstOrNull { it.first == language }?.second
        ?: labels.firstOrNull { it.first.take(2) == language.take(2) }?.second
        ?: labels.firstOrNull { it.first == "en_US" }?.second
        ?: name
