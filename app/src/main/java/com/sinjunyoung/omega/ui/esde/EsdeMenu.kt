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
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.ui.home.ActionMenuDialog
import com.sinjunyoung.omega.ui.home.MenuAction
import com.sinjunyoung.omega.ui.theme.ThemeMode
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class EsdeMenuPage { Main, Themes, Variants, ColorSchemes }

@Composable
fun EsdeMenu(paths: AppPaths, onDismiss: () -> Unit) {
    val context = LocalContext.current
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
    val title = stringResource(R.string.esde_menu_title)
    val dark = stringResource(R.string.theme_dark)
    val light = stringResource(R.string.theme_light)
    val themeLabel = stringResource(R.string.esde_menu_theme)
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

    when (page) {
        EsdeMenuPage.Main -> ActionMenuDialog(
            title = title,
            subtitle = current?.displayName,
            actions = buildList {
                add(MenuAction(themeLabel) { open(EsdeMenuPage.Themes) })
                if (variantLabel != null && variants.size > 1) add(MenuAction(variantLabel) { open(EsdeMenuPage.Variants) })
                if (schemeLabel != null && schemes.size > 1) add(MenuAction(schemeLabel) { open(EsdeMenuPage.ColorSchemes) })
            },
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
            ActionMenuDialog(title = themeLabel, actions = actions, onBack = { open(EsdeMenuPage.Main) }, onDismiss = close)
        }
        EsdeMenuPage.Variants -> {
            val actions = variants.map { option ->
                MenuAction(selected(label(option.labels, option.name, language), option.name == variant?.name)) {
                    ThemeSettings.updateChoices(context, choices.copy(variant = option.name))
                }
            }
            ActionMenuDialog(title = variantLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Main) }, onDismiss = close)
        }
        EsdeMenuPage.ColorSchemes -> {
            val actions = schemes.map { option ->
                MenuAction(selected(label(option.labels, option.name, language), option.name == scheme?.name)) {
                    ThemeSettings.updateChoices(context, choices.copy(colorScheme = option.name))
                }
            }
            ActionMenuDialog(title = schemeLabel.orEmpty(), actions = actions, onBack = { open(EsdeMenuPage.Main) }, onDismiss = close)
        }
    }
}

private fun label(labels: List<Pair<String, String>>, name: String, language: String): String =
    labels.firstOrNull { it.first == language }?.second
        ?: labels.firstOrNull { it.first.take(2) == language.take(2) }?.second
        ?: labels.firstOrNull { it.first == "en_US" }?.second
        ?: name
