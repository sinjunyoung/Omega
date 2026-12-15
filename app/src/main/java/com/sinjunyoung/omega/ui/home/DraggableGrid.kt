package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.home.TileSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.roundToInt

sealed interface DropTarget {
    data object End : DropTarget

    data class Merge(val target: HomeTile) : DropTarget

    data class Reorder(val index: Int) : DropTarget
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DraggableGrid(
    tiles: List<HomeTile>,
    allowMerge: Boolean,
    movingKey: String?,
    onOpen: (HomeTile) -> Unit,
    onMenu: (HomeTile) -> Unit,
    showSystem: Boolean = false,
    onDrop: (HomeTile, DropTarget) -> Unit,
    onMoveStep: (HomeTile, Int) -> Unit,
    onMoveDone: () -> Unit,
    tileSize: TileSize,
    images: TileImages,
    onVisible: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
    focusEnabled: Boolean = true,
    focusKey: String? = null,
) {
    val gridState = rememberLazyGridState()
    val focusRequesters = remember { HashMap<String, FocusRequester>() }
    val focusPresent = focusKey != null && tiles.any { it.key == focusKey }
    LaunchedEffect(focusKey, focusEnabled, focusPresent) {
        val key = focusKey ?: return@LaunchedEffect
        if (!focusEnabled) {
            return@LaunchedEffect
        }
        val index = tiles.indexOfFirst { it.key == key }
        if (index < 0) {
            return@LaunchedEffect
        }
        if (gridState.layoutInfo.visibleItemsInfo.none { it.key == key }) {
            gridState.scrollToItem(index)
        }
        withFrameNanos { }
        runCatching { focusRequesters[key]?.requestFocus() }
    }
    val currentOnVisible by rememberUpdatedState(onVisible)
    LaunchedEffect(gridState) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.map { it.key as String } }
            .distinctUntilChanged()
            .collect { currentOnVisible(it) }
    }
    val currentTiles by rememberUpdatedState(tiles)
    val currentAllowMerge by rememberUpdatedState(allowMerge)
    val currentMovingKey by rememberUpdatedState(movingKey)

    var dragKey by remember { mutableStateOf<String?>(null) }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    var grab by remember { mutableStateOf(Offset.Zero) }
    var dragSize by remember { mutableStateOf(IntSize.Zero) }
    var travelled by remember { mutableFloatStateOf(0f) }
    var hoverMergeKey by remember { mutableStateOf<String?>(null) }

    val tapSlop = with(LocalDensity.current) { 12.dp.toPx() }
    val edge = with(LocalDensity.current) { 96.dp.toPx() }

    fun itemAt(position: Offset): LazyGridItemInfo? = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
        Rect(
            Offset(info.offset.x.toFloat(), info.offset.y.toFloat()),
            androidx.compose.ui.geometry.Size(info.size.width.toFloat(), info.size.height.toFloat()),
        ).contains(position)
    }

    fun inMergeZone(info: LazyGridItemInfo, position: Offset): Boolean {
        val insetX = info.size.width * 0.22f
        val insetY = info.size.height * 0.18f
        return Rect(
            info.offset.x + insetX,
            info.offset.y + insetY,
            info.offset.x + info.size.width - insetX,
            info.offset.y + info.size.height * 0.7f,
        ).contains(position)
    }

    fun updateHover() {
        val dragged = currentTiles.firstOrNull { it.key == dragKey }
        val info = itemAt(pointer)
        hoverMergeKey = if (
            currentAllowMerge && dragged is HomeTile.Game && info != null && info.key != dragKey && inMergeZone(info, pointer)
        ) {
            info.key as String
        } else {
            null
        }
    }

    fun finishDrag() {
        val dragged = currentTiles.firstOrNull { it.key == dragKey }
        val info = itemAt(pointer)
        dragKey = null
        hoverMergeKey = null
        if (dragged == null) {
            return
        }
        if (travelled < tapSlop) {
            onMenu(dragged)
            return
        }
        if (info == null) {
            onDrop(dragged, DropTarget.End)
            return
        }
        if (info.key == dragged.key) {
            return
        }
        val target = currentTiles.firstOrNull { it.key == info.key } ?: return
        if (currentAllowMerge && dragged is HomeTile.Game && inMergeZone(info, pointer)) {
            onDrop(dragged, DropTarget.Merge(target))
        } else {
            onDrop(dragged, DropTarget.Reorder(info.index))
        }
    }

    LaunchedEffect(dragKey) {
        while (dragKey != null) {
            val height = gridState.layoutInfo.viewportSize.height
            val delta = when {
                pointer.y < edge -> -16f
                pointer.y > height - edge -> 16f
                else -> 0f
            }
            if (delta != 0f) {
                gridState.scrollBy(delta)
                updateHover()
            }
            delay(16)
        }
    }

    val configuration = LocalConfiguration.current
    val shortSide = minOf(configuration.screenWidthDp, configuration.screenHeightDp).dp
    BoxWithConstraints(modifier = modifier) {
        val target = shortSide / tileSize.rowsOnShortSide
        val columns = (maxWidth / target).toInt().coerceAtLeast(2)
        val cell = maxWidth / columns
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier
                .fillMaxSize()
                .onPreviewKeyEvent { event ->
                    val moving = currentMovingKey ?: return@onPreviewKeyEvent false
                    val tile = currentTiles.firstOrNull { it.key == moving } ?: return@onPreviewKeyEvent false
                    if (event.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent true
                    }
                    val columns = (gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
                    when (event.key) {
                        Key.DirectionLeft -> onMoveStep(tile, -1)
                        Key.DirectionRight -> onMoveStep(tile, 1)
                        Key.DirectionUp -> onMoveStep(tile, -columns)
                        Key.DirectionDown -> onMoveStep(tile, columns)
                        Key.ButtonA, Key.ButtonB, Key.Enter, Key.DirectionCenter, Key.Back -> onMoveDone()
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .pointerInput(Unit) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { position ->
                            val info = itemAt(position) ?: return@detectDragGesturesAfterLongPress
                            dragKey = info.key as String
                            pointer = position
                            grab = position - Offset(info.offset.x.toFloat(), info.offset.y.toFloat())
                            dragSize = info.size
                            travelled = 0f
                        },
                        onDrag = { change, amount ->
                            if (dragKey != null) {
                                change.consume()
                                pointer += amount
                                travelled += amount.getDistance()
                                updateHover()
                            }
                        },
                        onDragEnd = { finishDrag() },
                        onDragCancel = {
                            val dragged = currentTiles.firstOrNull { it.key == dragKey }
                            dragKey = null
                            hoverMergeKey = null
                            if (dragged != null && travelled < tapSlop) {
                                onMenu(dragged)
                            }
                        },
                    )
                },
        ) {
            items(currentTiles, key = { it.key }) { tile ->
                var focused by remember(tile.key) { mutableStateOf(false) }
                TileView(
                    tile = tile,
                    highlighted = tile.key == hoverMergeKey || tile.key == movingKey,
                    cell = cell,
                    images = images,
                    showSystem = showSystem,
                    onMenu = if (tile is HomeTile.Game && dragKey == null) ({ onMenu(tile) }) else null,
                    modifier = Modifier
                        .animateItem()
                        .alpha(if (tile.key == dragKey) 0.25f else 1f)
                        .focusBorder(focused && focusEnabled)
                        .clip(RoundedCornerShape(12.dp))
                        .focusRequester(focusRequesters.getOrPut(tile.key) { FocusRequester() })
                        .focusProperties { canFocus = focusEnabled }
                        .onPreviewKeyEvent { event ->
                            if (currentMovingKey != null || event.type != KeyEventType.KeyUp) {
                                return@onPreviewKeyEvent false
                            }
                            when (event.key) {
                                Key.ButtonA -> {
                                    onOpen(tile)
                                    true
                                }
                                Key.ButtonX, Key.ButtonY, Key.Menu -> {
                                    onMenu(tile)
                                    true
                                }
                                else -> false
                            }
                        }
                        .onFocusChanged { focused = it.isFocused }
                        .clickable(enabled = dragKey == null) { onOpen(tile) },
                )
            }
        }

        val floating = currentTiles.firstOrNull { it.key == dragKey }
        if (floating != null) {
            val density = LocalDensity.current
            Box(
                modifier = Modifier
                    .offset { IntOffset((pointer.x - grab.x).roundToInt(), (pointer.y - grab.y).roundToInt()) }
                    .size(with(density) { dragSize.width.toDp() }, with(density) { dragSize.height.toDp() })
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
            ) {
                TileView(tile = floating, highlighted = false, cell = cell, images = images)
            }
        }
    }
}
