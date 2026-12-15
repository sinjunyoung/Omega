package com.sinjunyoung.omega.ui.game

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.game.ScreenLayoutGeometry
import com.sinjunyoung.omega.game.ScreenPlacement
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ScreenLayoutEditor(
    aspects: FloatArray,
    nativeWidths: FloatArray,
    initial: ScreenPlacement?,
    onPreview: (ScreenPlacement) -> Unit,
    onCancel: () -> Unit,
    onSave: (ScreenPlacement) -> Unit,
) {
    val density = LocalDensity.current
    val snapDistance = with(density) { 8.dp.toPx() }
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onCancel)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val geometry = remember(width, height, aspects[0], aspects[1]) {
            ScreenLayoutGeometry(width, height, aspects, nativeWidths, snapDistance)
        }
        var placement by remember(geometry) { mutableStateOf(geometry.fit(initial)) }
        var selected by remember { mutableIntStateOf(1) }
        val current by rememberUpdatedState(placement)

        LaunchedEffect(placement) { onPreview(geometry.normalize(placement)) }
        LaunchedEffect(Unit) { focus.requestFocus() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) {
                        return@onPreviewKeyEvent false
                    }
                    val rect = current[selected]
                    when (event.key) {
                        Key.DirectionLeft -> placement = geometry.move(current, selected, rect.offset(-1f, 0f), snap = false)
                        Key.DirectionRight -> placement = geometry.move(current, selected, rect.offset(1f, 0f), snap = false)
                        Key.DirectionUp -> placement = geometry.move(current, selected, rect.offset(0f, -1f), snap = false)
                        Key.DirectionDown -> placement = geometry.move(current, selected, rect.offset(0f, 1f), snap = false)
                        Key.ButtonL1 -> placement = geometry.scale(current, selected, rect.width - 2f, snap = false)
                        Key.ButtonR1 -> placement = geometry.scale(current, selected, rect.width + 2f, snap = false)
                        Key.DirectionCenter, Key.Enter, Key.ButtonA -> selected = 1 - selected
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .pointerInput(geometry) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val hit = when {
                            current[selected].contains(down.position.x, down.position.y) -> selected
                            current[1 - selected].contains(down.position.x, down.position.y) -> 1 - selected
                            else -> null
                        }
                        if (hit != null) {
                            selected = hit
                        }
                        val index = selected
                        var pressedCount = 1
                        var start = current[index]
                        var pan = Offset.Zero
                        var intendedWidth = start.width
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.count { it.pressed }
                            if (pressed != pressedCount) {
                                pressedCount = pressed
                                start = current[index]
                                pan = Offset.Zero
                                intendedWidth = start.width
                            } else if (pressed >= 2) {
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    intendedWidth *= zoom
                                    placement = geometry.scale(current, index, intendedWidth, snap = true)
                                    val actual = placement[index].width
                                    if (abs(actual - intendedWidth) > geometry.snapDistance) {
                                        intendedWidth = actual
                                    }
                                }
                            } else if (pressed == 1 && hit == index) {
                                pan += event.calculatePan()
                                placement = geometry.move(current, index, start.offset(pan.x, pan.y), snap = true)
                            }
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            val accent = MaterialTheme.colorScheme.primary
            Canvas(modifier = Modifier.fillMaxSize()) {
                for (index in 0..1) {
                    val rect = placement[index]
                    val chosen = index == selected
                    drawRect(
                        color = if (chosen) accent.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.05f),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                    )
                    drawRect(
                        color = if (chosen) accent else Color.White.copy(alpha = 0.7f),
                        topLeft = Offset(rect.left, rect.top),
                        size = Size(rect.width, rect.height),
                        style = Stroke(width = if (chosen) 3.dp.toPx() else 1.5.dp.toPx()),
                    )
                }
            }
            for (index in 0..1) {
                val rect = placement[index]
                val name = stringResource(if (index == 0) R.string.game_layout_top_screen else R.string.game_layout_bottom_screen)
                val scale = geometry.scaleOf(index, rect)
                Text(
                    text = if (scale > 0f) String.format(Locale.US, "%s ×%.2f", name, scale) else name,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .offset { IntOffset(rect.left.roundToInt() + 6, rect.top.roundToInt() + 6) }
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (index == selected) accent.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            val barAtTop = placement[selected].centerY > height / 2f
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(if (barAtTop) Alignment.TopCenter else Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EditorButton(stringResource(R.string.game_layout_edit_reset), onClick = { placement = geometry.defaultPlacement() })
                    EditorButton(stringResource(R.string.common_cancel), onClick = onCancel)
                    EditorButton(stringResource(R.string.game_layout_edit_save), primary = true, onClick = { onSave(geometry.normalize(placement)) })
                }
                Text(
                    text = stringResource(R.string.game_layout_edit_hint),
                    fontSize = 11.sp,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.6f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun EditorButton(label: String, primary: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Text(
        text = label,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        color = if (primary) colors.onPrimary else Color.White,
        modifier = Modifier
            .clip(shape)
            .background(if (primary) colors.primary else Color.Black.copy(alpha = 0.7f))
            .border(1.dp, Color.White.copy(alpha = 0.6f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}
