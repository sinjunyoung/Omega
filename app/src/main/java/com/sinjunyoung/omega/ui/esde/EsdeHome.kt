package com.sinjunyoung.omega.ui.esde

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.ui.common.BusyCircle
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private sealed interface EsdeState {
    data object Loading : EsdeState
    data object Missing : EsdeState
    data object Empty : EsdeState
    class Ready(val data: SystemViewData) : EsdeState
}

@Composable
fun EsdeHome(onPlay: (RomEntry) -> Unit) {
    val context = LocalContext.current
    val paths = remember { AppPaths(context) }
    val controller = remember { HomeController(context) }
    val assets = remember { EsdeAssets() }
    val themeId = ThemeSettings.esde ?: return
    val choices = ThemeSettings.esdeChoices
    var menu by remember { mutableStateOf(false) }
    var cursor by rememberSaveable { mutableIntStateOf(0) }
    val gamesFormat = stringResource(R.string.esde_game_count)
    val favoritesFormat = stringResource(R.string.esde_favorite_count)
    val pending = stringResource(R.string.esde_gamelist_pending)

    LaunchedEffect(Unit) { controller.load() }

    val layout = controller.layout
    val summaries = remember(controller.roms, controller.marks, layout) {
        val roms = controller.roms.values
        val favorites = controller.marks.favorites.mapNotNull { controller.roms[it]?.system }.groupingBy { it }.eachCount()
        val counts = roms.groupingBy { it.system }.eachCount()
        GameSystem.entries.filter { (counts[it] ?: 0) > 0 }.map { system ->
            SystemSummary(system, context.getString(system.nameRes), counts[system] ?: 0, favorites[system] ?: 0)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        val screen = EsdeScreen(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val state by produceState<EsdeState>(EsdeState.Loading, themeId, choices, summaries, screen, layout) {
            while (!controller.loaded) {
                delay(100)
            }
            value = withContext(Dispatchers.IO) {
                val theme = ThemeCatalog.find(paths.themes, themeId)
                when {
                    theme == null -> EsdeState.Missing
                    summaries.isEmpty() -> EsdeState.Empty
                    else -> EsdeState.Ready(
                        SystemViewLoader.load(
                            theme = theme,
                            choices = choices,
                            systems = summaries,
                            screen = screen,
                            assets = assets,
                            locale = Locale.getDefault().let { "${it.language}_${it.country}" },
                            homePath = paths.userRoot,
                            counts = GameCountText({ gamesFormat.format(it) }, { favoritesFormat.format(it) }),
                        ),
                    )
                }
            }
        }

        when (val current = state) {
            EsdeState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BusyCircle() }
            EsdeState.Missing -> EsdeMessage(stringResource(R.string.esde_theme_missing)) { menu = true }
            EsdeState.Empty -> EsdeMessage(stringResource(R.string.esde_no_games)) { menu = true }
            is EsdeState.Ready -> EsdeSystemView(
                data = current.data,
                screen = screen,
                assets = assets,
                initialCursor = cursor,
                onCursor = { cursor = it },
                onOpen = { Toast.makeText(context, pending, Toast.LENGTH_SHORT).show() },
                onMenu = { menu = true },
            )
        }
    }

    if (menu) {
        EsdeMenu(paths = paths, onDismiss = { menu = false })
    }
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
