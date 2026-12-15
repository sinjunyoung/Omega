package com.sinjunyoung.omega.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.core.view.WindowCompat

enum class ThemeMode {
    System,
    Dark,
    Light,
}

object ThemeSettings {
    private const val PREFERENCES = "omega_theme"
    private const val KEY_MODE = "mode"

    var mode by mutableStateOf(ThemeMode.System)
        private set

    fun load(context: Context) {
        val stored = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY_MODE, null)
        mode = ThemeMode.entries.firstOrNull { it.name == stored } ?: ThemeMode.System
    }

    fun update(context: Context, value: ThemeMode) {
        mode = value
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(KEY_MODE, value.name).apply()
    }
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
    val darkTheme = when (ThemeSettings.mode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
    }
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
