package com.sinjunyoung.omega.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.ui.controls.ControlItem
import com.sinjunyoung.omega.ui.controls.PadButtons
import kotlin.math.roundToInt

typealias ButtonHandler = (EmulatorButton, Boolean) -> Unit

/** Stick 0 (left) or 1 (right), x and y from -1 to 1 with y down, as GamepadInput sends them. */
typealias AnalogHandler = (Int, Float, Float) -> Unit

@Composable
fun PortraitTouchControls(pad: PadButtons, onButton: ButtonHandler, onAnalog: AnalogHandler, modifier: Modifier = Modifier) {
    val (left, right) = shoulderSides(pad.shoulders)
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        if (left.isNotEmpty() || right.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                ShoulderRow(left, onButton)
                ShoulderRow(right, onButton)
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DPad(onButton)
            FaceButtons(pad.face, onButton)
        }
        if (pad.sticks > 0) {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Stick(0, leftStickLabel(pad), onAnalog, 110.dp)
                if (pad.sticks > 1) {
                    Stick(1, pad.rightStick, onAnalog, 110.dp)
                }
            }
        }
        if (pad.system.isNotEmpty()) {
            Spacer(modifier = Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
                pad.system.forEach { MenuButton(it, onButton) }
            }
        }
    }
}

@Composable
fun LandscapeTouchControls(pad: PadButtons, onButton: ButtonHandler, onAnalog: AnalogHandler, modifier: Modifier = Modifier) {
    val (left, right) = shoulderSides(pad.shoulders)
    // The system buttons are split between the two sides, as SELECT and START were.
    val leftSystem = pad.system.take(pad.system.size / 2)
    val rightSystem = pad.system.drop(pad.system.size / 2)
    Row(
        modifier = modifier.fillMaxSize().padding(16.dp).alpha(0.6f),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            ShoulderRow(left, onButton)
            // Sticks sit beside the D-pad and face buttons, on the inner side: there is no height to spare for a row of their own.
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DPad(onButton, if (pad.sticks > 0) 44.dp else 52.dp)
                if (pad.sticks > 0) {
                    Stick(0, leftStickLabel(pad), onAnalog, 96.dp)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { leftSystem.forEach { MenuButton(it, onButton) } }
        }
        Column(
            modifier = Modifier.fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            ShoulderRow(right, onButton)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pad.sticks > 1) {
                    Stick(1, pad.rightStick, onAnalog, 96.dp)
                }
                FaceButtons(pad.face, onButton)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rightSystem.forEach { MenuButton(it, onButton) } }
        }
    }
}

/** Left-hand shoulders (L…) and right-hand ones (R…), each from the top: L2/R2, then L/R, then L3/R3. */
private fun shoulderSides(shoulders: List<ControlItem>): Pair<List<ControlItem>, List<ControlItem>> {
    val order = listOf(InputControl.L2, InputControl.R2, InputControl.L, InputControl.R, InputControl.L3, InputControl.R3)
    val sorted = shoulders.sortedBy { order.indexOf(it.control) }
    return sorted.partition { it.control.name.startsWith("L") }
}

/** Shoulders of one side stacked from the top, so the higher ones (L2/R2) sit above L/R as on the console. */
@Composable
private fun ShoulderRow(items: List<ControlItem>, onButton: ButtonHandler) {
    if (items.isEmpty()) {
        Spacer(modifier = Modifier.size(0.dp))
        return
    }
    val height = if (items.size > 2) 32.dp else 40.dp
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.forEach { item ->
            val button = item.control.button ?: return@forEach
            PadButton(item.badge, button, onButton, 96.dp, height, RoundedCornerShape(12.dp))
        }
    }
}

@Composable
private fun FaceButtons(items: List<ControlItem>, onButton: ButtonHandler) {
    val buttons = items.filter { it.control.button != null }
    when {
        buttons.isEmpty() -> Spacer(modifier = Modifier.size(0.dp))
        buttons.size <= 2 -> TwoButtons(buttons, onButton)
        buttons.size <= 4 -> Diamond(buttons, onButton)
        else -> TwoRows(buttons, onButton)
    }
}

/**
 * Two buttons on a diagonal, as on the NES and Game Boy. The one in the RetroPad's right-hand seat (A, then X)
 * goes top right, so each console's main button lands where its pad has it (NES A, N64 A, Neo Geo Pocket B).
 */
@Composable
private fun TwoButtons(items: List<ControlItem>, onButton: ButtonHandler) {
    val rank = listOf(InputControl.A, InputControl.X, InputControl.B, InputControl.Y)
    val sorted = items.sortedBy { rank.indexOf(it.control) }
    Box(modifier = Modifier.size(150.dp)) {
        sorted.getOrNull(0)?.let { FaceButton(it, onButton, 64.dp, Modifier.align(Alignment.TopEnd)) }
        sorted.getOrNull(1)?.let { FaceButton(it, onButton, 64.dp, Modifier.align(Alignment.BottomStart)) }
    }
}

/** Up to four buttons in the RetroPad's own seats: X top, Y left, A right, B bottom. */
@Composable
private fun Diamond(items: List<ControlItem>, onButton: ButtonHandler) {
    Box(modifier = Modifier.size(150.dp)) {
        items.forEach { item ->
            val align = when (item.control) {
                InputControl.X -> Alignment.TopCenter
                InputControl.Y -> Alignment.CenterStart
                InputControl.A -> Alignment.CenterEnd
                else -> Alignment.BottomCenter
            }
            FaceButton(item, onButton, 50.dp, Modifier.align(align))
        }
    }
}

/** Six-button pads (Mega Drive, Saturn, arcade): by name, A B C (1 2 3) below and X Y Z (4 5 6) above. */
@Composable
private fun TwoRows(items: List<ControlItem>, onButton: ButtonHandler) {
    val sorted = items.sortedBy { it.badge }
    val perRow = (sorted.size + 1) / 2
    val bottom = sorted.take(perRow)
    val top = sorted.drop(perRow)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 20.dp)) {
            top.forEach { FaceButton(it, onButton, 46.dp) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            bottom.forEach { FaceButton(it, onButton, 46.dp) }
        }
    }
}

@Composable
private fun FaceButton(item: ControlItem, onButton: ButtonHandler, size: Dp, modifier: Modifier = Modifier) {
    val button = item.control.button ?: return
    PadButton(item.badge, button, onButton, size, size, CircleShape, modifier)
}

private fun leftStickLabel(pad: PadButtons): String = if (pad.sticks > 1) "L" else ""

/**
 * An analog stick: the knob follows the finger from where it lands, stays on the rim when the finger goes past it,
 * and springs back to the centre, sending (0, 0), when it lifts.
 */
@Composable
private fun Stick(stick: Int, label: String, onAnalog: AnalogHandler, size: Dp) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    val currentOnAnalog by rememberUpdatedState(onAnalog)
    val colors = MaterialTheme.colorScheme
    val knobSize = size * 0.42f
    val travel = (size - knobSize) / 2

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.surfaceVariant.copy(alpha = 0.6f))
            .pointerInput(stick) {
                val radius = this.size.width / 2f
                val center = Offset(radius, this.size.height / 2f)
                fun move(position: Offset) {
                    var value = (position - center) / radius
                    val length = value.getDistance()
                    if (length > 1f) {
                        value /= length
                    }
                    knob = value
                    currentOnAnalog(stick, value.x, value.y)
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    move(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            break
                        }
                        move(change.position)
                        change.consume()
                    }
                    knob = Offset.Zero
                    currentOnAnalog(stick, 0f, 0f)
                }
            },
    ) {
        val held = knob != Offset.Zero
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset((knob.x * travel.toPx()).roundToInt(), (knob.y * travel.toPx()).roundToInt()) }
                .size(knobSize)
                .clip(CircleShape)
                .background(if (held) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.5f)),
        ) {
            if (label.isNotEmpty()) {
                Text(text = label, fontSize = 14.sp, color = if (held) colors.onPrimary else colors.surface)
            }
        }
    }
}

@Composable
private fun DPad(onButton: ButtonHandler, key: Dp = 52.dp) {
    val shape = RoundedCornerShape(8.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PadButton("▲", EmulatorButton.Up, onButton, key, key, shape)
        Row {
            PadButton("◀", EmulatorButton.Left, onButton, key, key, shape)
            Spacer(modifier = Modifier.size(key))
            PadButton("▶", EmulatorButton.Right, onButton, key, key, shape)
        }
        PadButton("▼", EmulatorButton.Down, onButton, key, key, shape)
    }
}

@Composable
private fun MenuButton(item: ControlItem, onButton: ButtonHandler) {
    val button = item.control.button ?: return
    PadButton(item.badge, button, onButton, 80.dp, 32.dp, RoundedCornerShape(16.dp))
}

@Composable
private fun PadButton(
    label: String,
    button: EmulatorButton,
    onButton: ButtonHandler,
    width: Dp = 64.dp,
    height: Dp = 64.dp,
    shape: Shape = CircleShape,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnButton by rememberUpdatedState(onButton)
    val colors = MaterialTheme.colorScheme

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(width, height)
            .clip(shape)
            .background(if (pressed) colors.primary else colors.surfaceVariant)
            .pointerInput(button) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    currentOnButton(button, true)
                    waitForUpOrCancellation()
                    pressed = false
                    currentOnButton(button, false)
                }
            },
    ) {
        Text(
            text = label,
            fontSize = if (label.length > 2) 11.sp else 18.sp,
            color = if (pressed) colors.onPrimary else colors.onSurfaceVariant,
        )
    }
}
