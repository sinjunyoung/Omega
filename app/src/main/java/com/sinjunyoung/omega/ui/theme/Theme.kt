package com.sinjunyoung.omega.ui.theme

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.core.view.WindowCompat
import com.sinjunyoung.omega.esde.ThemeChoices

enum class ThemeMode {
    Dark,
    Light,
}

object ThemeSettings {
    private const val PREFERENCES = "omega_theme"
    private const val KEY_MODE = "mode"
    private const val KEY_ESDE = "esde_theme"
    private const val KEY_VARIANT = "esde_variant"
    private const val KEY_COLOR_SCHEME = "esde_color_scheme"
    private const val KEY_FONT_SIZE = "esde_font_size"
    private const val KEY_ASPECT_RATIO = "esde_aspect_ratio"
    private const val KEY_LANGUAGE = "esde_language"
    private const val KEY_TRANSITIONS = "esde_transitions"
    private const val KEY_NAVIGATION_SOUNDS = "esde_navigation_sounds"
    private const val KEY_CLOCK = "esde_clock"
    private const val KEY_HELP_PROMPTS = "esde_help_prompts"

    var mode by mutableStateOf(ThemeMode.Dark)
        private set

    var esde by mutableStateOf<String?>(null)
        private set

    var esdeChoices by mutableStateOf(ThemeChoices())
        private set

    /** Bumped when the theme downloader changes the themes folder, so the theme in use is read again. */
    var esdeRevision by mutableIntStateOf(0)
        private set

    fun themesChanged() {
        esdeRevision++
    }

    /** ES-DE's NavigationSounds setting, on by default as there. */
    var navigationSounds by mutableStateOf(true)
        private set

    /** ES-DE's DisplayClock setting: the theme's clock, off by default as there. */
    var esdeClock by mutableStateOf(false)
        private set

    /** ES-DE's ShowHelpPrompts setting: the theme's helpsystem, on by default. */
    var esdeHelpPrompts by mutableStateOf(true)
        private set

    val dark: Boolean get() = esde != null || mode == ThemeMode.Dark

    fun load(context: Context) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val stored = preferences.getString(KEY_MODE, null)
        mode = ThemeMode.entries.firstOrNull { it.name == stored } ?: if (systemDark(context)) ThemeMode.Dark else ThemeMode.Light
        esde = preferences.getString(KEY_ESDE, null)
        esdeChoices = ThemeChoices(
            variant = preferences.getString(KEY_VARIANT, null).orEmpty(),
            colorScheme = preferences.getString(KEY_COLOR_SCHEME, null).orEmpty(),
            fontSize = preferences.getString(KEY_FONT_SIZE, null).orEmpty(),
            aspectRatio = preferences.getString(KEY_ASPECT_RATIO, null) ?: "automatic",
            language = preferences.getString(KEY_LANGUAGE, null) ?: "automatic",
            transitions = preferences.getString(KEY_TRANSITIONS, null) ?: "automatic",
        )
        navigationSounds = preferences.getBoolean(KEY_NAVIGATION_SOUNDS, true)
        esdeClock = preferences.getBoolean(KEY_CLOCK, false)
        esdeHelpPrompts = preferences.getBoolean(KEY_HELP_PROMPTS, true)
    }

    fun updateClock(context: Context, on: Boolean) {
        esdeClock = on
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_CLOCK, on).apply()
    }

    fun updateHelpPrompts(context: Context, on: Boolean) {
        esdeHelpPrompts = on
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_HELP_PROMPTS, on).apply()
    }

    fun updateNavigationSounds(context: Context, on: Boolean) {
        navigationSounds = on
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(KEY_NAVIGATION_SOUNDS, on).apply()
    }

    fun update(context: Context, value: ThemeMode) {
        mode = value
        esde = null
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(KEY_MODE, value.name).remove(KEY_ESDE).apply()
    }

    fun useEsde(context: Context, id: String) {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        if (esde != id) {
            esdeChoices = ThemeChoices()
            preferences.edit()
                .remove(KEY_VARIANT).remove(KEY_COLOR_SCHEME).remove(KEY_FONT_SIZE)
                .remove(KEY_ASPECT_RATIO).remove(KEY_LANGUAGE).remove(KEY_TRANSITIONS)
                .apply()
        }
        esde = id
        preferences.edit().putString(KEY_ESDE, id).apply()
    }

    fun updateChoices(context: Context, choices: ThemeChoices) {
        esdeChoices = choices
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
            .putString(KEY_VARIANT, choices.variant)
            .putString(KEY_COLOR_SCHEME, choices.colorScheme)
            .putString(KEY_FONT_SIZE, choices.fontSize)
            .putString(KEY_ASPECT_RATIO, choices.aspectRatio)
            .putString(KEY_LANGUAGE, choices.language)
            .putString(KEY_TRANSITIONS, choices.transitions)
            .apply()
    }

    private fun systemDark(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}

class WallpaperInk(
    val text: Color,
    val shadow: Color,
    val backdrop: Color,
    val scrim: Color,
    val folder: Color,
    val focusFill: Color,
    val focusStroke: Color,
)

private val DarkInk = WallpaperInk(
    text = Color.White,
    shadow = Color.Black.copy(alpha = 0.75f),
    backdrop = Color.Transparent,
    scrim = Color.Black.copy(alpha = 0.4f),
    folder = Color.White.copy(alpha = 0.28f),
    focusFill = Color(0xFFFFFFFF),
    focusStroke = Color(0xFFD9D9DE),
)

private val LightInk = WallpaperInk(
    text = Color(0xFF1B1B1F),
    shadow = Color.White.copy(alpha = 0.8f),
    backdrop = Color.White.copy(alpha = 0.4f),
    scrim = Color.White.copy(alpha = 0.55f),
    folder = Color.White.copy(alpha = 0.6f),
    focusFill = Color(0xFF000000),
    focusStroke = Color(0xFF3A3A40),
)

private val LocalWallpaperInk = staticCompositionLocalOf { DarkInk }

val wallpaperInk: WallpaperInk
    @Composable
    @ReadOnlyComposable
    get() = LocalWallpaperInk.current

val WallpaperText: Color
    @Composable
    @ReadOnlyComposable
    get() = LocalWallpaperInk.current.text

val WallpaperTextStyle: TextStyle
    @Composable
    @ReadOnlyComposable
    get() = LocalWallpaperInk.current.let { TextStyle(color = it.text, shadow = Shadow(color = it.shadow, blurRadius = 6f)) }

@Composable
fun OmegaTheme(content: @Composable () -> Unit) {
    val darkTheme = ThemeSettings.dark
    val context = LocalContext.current
    val colorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalWallpaperInk provides if (darkTheme) DarkInk else LightInk) {
        MaterialTheme(colorScheme = colorScheme, content = content)
    }
}
