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

// The home screen's parts: an open folder over the home screen, the random game bar, the bar colours over a wallpaper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun wallpaperBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = Color.Transparent,
    scrolledContainerColor = Color.Transparent,
    titleContentColor = WallpaperText,
    actionIconContentColor = WallpaperText,
    navigationIconContentColor = WallpaperText,
)

@Composable
internal fun matchStatus(entry: RomEntry?): String? {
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
internal fun RandomGameBar(enabled: Boolean, onRandom: () -> Unit, bar: @Composable () -> Unit) {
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
internal fun FolderOverlay(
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
