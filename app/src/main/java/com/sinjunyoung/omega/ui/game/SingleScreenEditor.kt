package com.sinjunyoung.omega.ui.game

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.game.ScreenRect
import com.sinjunyoung.omega.game.SingleScreenGeometry
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Edits where a single-screen game is drawn for the custom fit. Drag inside to move, pinch to resize
 * keeping the ratio, drag a corner handle to change width and height independently.
 */
@Composable
fun SingleScreenEditor(
    aspect: Float,
    initial: ScreenRect?,
    onPreview: (ScreenRect) -> Unit,
    onCancel: () -> Unit,
    onSave: (ScreenRect) -> Unit,
) {
    val density = LocalDensity.current
    val handleRadius = with(density) { 28.dp.toPx() }
    val snapDistance = with(density) { 8.dp.toPx() }
    BackHandler(onBack = onCancel)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val geometry = remember(width, height, aspect) { SingleScreenGeometry(width, height, aspect, snapDistance) }
        var rect by remember(geometry) { mutableStateOf(geometry.fit(initial)) }
        var lockRatio by remember { mutableStateOf(false) }
        val current by rememberUpdatedState(rect)
        val locked by rememberUpdatedState(lockRatio)

        // The game follows the rectangle once it stops changing, so dragging stays smooth.
        LaunchedEffect(rect) {
            delay(PREVIEW_DELAY_MS)
            onPreview(geometry.normalize(rect))
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(geometry) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = current
                        val corners = listOf(
                            Offset(start.left, start.top),
                            Offset(start.right, start.top),
                            Offset(start.left, start.bottom),
                            Offset(start.right, start.bottom),
                        )
                        val corner = corners.indices
                            .minByOrNull { (corners[it] - down.position).getDistance() }
                            ?.takeIf { (corners[it] - down.position).getDistance() <= handleRadius }
                        val inside = start.contains(down.position.x, down.position.y)
                        if (corner == null && !inside) {
                            return@awaitEachGesture
                        }
                        var pan = Offset.Zero
                        var origin = start
                        var pressedCount = 1
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed != pressedCount) {
                                pressedCount = pressed
                                origin = current
                                pan = Offset.Zero
                            } else if (pressed >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    rect = geometry.scale(current, zoom)
                                }
                            } else if (corner != null) {
                                val point = event.changes.first().position
                                rect = geometry.dragCorner(origin, corner, point.x, point.y, locked)
                            } else {
                                pan += event.calculatePan()
                                rect = geometry.move(origin, pan.x, pan.y, snap = true)
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            val accent = MaterialTheme.colorScheme.primary
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(accent.copy(alpha = 0.12f), Offset(rect.left, rect.top), Size(rect.width, rect.height))
                drawRect(accent, Offset(rect.left, rect.top), Size(rect.width, rect.height), style = Stroke(width = 3.dp.toPx()))
                listOf(
                    Offset(rect.left, rect.top),
                    Offset(rect.right, rect.top),
                    Offset(rect.left, rect.bottom),
                    Offset(rect.right, rect.bottom),
                ).forEach { drawCircle(accent, radius = 9.dp.toPx(), center = it) }
            }
            EditorTag(text = "${rect.width.roundToInt()}×${rect.height.roundToInt()}", rect = rect, background = accent.copy(alpha = 0.85f))
            EditorBar(atTop = rect.centerY > height / 2f, hint = stringResource(R.string.game_fit_edit_hint)) {
                EditorButton(stringResource(R.string.game_layout_edit_reset), onClick = { rect = geometry.defaultRect() })
                EditorButton(
                    stringResource(if (lockRatio) R.string.game_fit_ratio_locked else R.string.game_fit_ratio_free),
                    primary = lockRatio,
                    onClick = { lockRatio = !lockRatio },
                )
                EditorButton(stringResource(R.string.common_cancel), onClick = onCancel)
                EditorButton(stringResource(R.string.game_layout_edit_save), primary = true, onClick = { onSave(geometry.normalize(rect)) })
            }
        }
    }
}

private const val PREVIEW_DELAY_MS = 120L
