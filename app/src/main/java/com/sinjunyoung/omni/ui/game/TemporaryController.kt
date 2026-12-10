package com.sinjunyoung.omni.ui.game

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omni.core.EmulatorButton

@Composable
fun TemporaryController(onButton: (EmulatorButton, Boolean) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            PadButton("L", EmulatorButton.L, onButton, width = 96.dp, height = 40.dp, shape = RoundedCornerShape(12.dp))
            PadButton("R", EmulatorButton.R, onButton, width = 96.dp, height = 40.dp, shape = RoundedCornerShape(12.dp))
        }
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DPad(onButton)
            Row(verticalAlignment = Alignment.Bottom) {
                PadButton("B", EmulatorButton.B, onButton)
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    PadButton("A", EmulatorButton.A, onButton)
                    Spacer(modifier = Modifier.height(32.dp))
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            PadButton("SELECT", EmulatorButton.Select, onButton, width = 80.dp, height = 32.dp, shape = RoundedCornerShape(16.dp))
            Spacer(modifier = Modifier.width(24.dp))
            PadButton("START", EmulatorButton.Start, onButton, width = 80.dp, height = 32.dp, shape = RoundedCornerShape(16.dp))
        }
    }
}

@Composable
private fun DPad(onButton: (EmulatorButton, Boolean) -> Unit) {
    val key = 52.dp
    val shape = RoundedCornerShape(8.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        PadButton("▲", EmulatorButton.Up, onButton, width = key, height = key, shape = shape)
        Row {
            PadButton("◀", EmulatorButton.Left, onButton, width = key, height = key, shape = shape)
            Spacer(modifier = Modifier.size(key))
            PadButton("▶", EmulatorButton.Right, onButton, width = key, height = key, shape = shape)
        }
        PadButton("▼", EmulatorButton.Down, onButton, width = key, height = key, shape = shape)
    }
}

@Composable
private fun PadButton(
    label: String,
    button: EmulatorButton,
    onButton: (EmulatorButton, Boolean) -> Unit,
    width: Dp = 64.dp,
    height: Dp = 64.dp,
    shape: Shape = CircleShape,
) {
    var pressed by remember { mutableStateOf(false) }
    val currentOnButton by rememberUpdatedState(onButton)
    val colors = MaterialTheme.colorScheme

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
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
