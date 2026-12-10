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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.core.EmulatorButton

typealias ButtonHandler = (EmulatorButton, Boolean) -> Unit

@Composable
fun PortraitTouchControls(onButton: ButtonHandler, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            ShoulderButton("L", EmulatorButton.L, onButton)
            ShoulderButton("R", EmulatorButton.R, onButton)
        }
        Spacer(modifier = Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DPad(onButton)
            FaceButtons(onButton)
        }
        Spacer(modifier = Modifier.height(24.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            MenuButton("SELECT", EmulatorButton.Select, onButton)
            Spacer(modifier = Modifier.width(24.dp))
            MenuButton("START", EmulatorButton.Start, onButton)
        }
    }
}

@Composable
fun LandscapeTouchControls(onButton: ButtonHandler, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxSize().padding(16.dp).alpha(0.6f),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            ShoulderButton("L", EmulatorButton.L, onButton)
            DPad(onButton)
            MenuButton("SELECT", EmulatorButton.Select, onButton)
        }
        Column(
            modifier = Modifier.fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End,
        ) {
            ShoulderButton("R", EmulatorButton.R, onButton)
            FaceButtons(onButton)
            MenuButton("START", EmulatorButton.Start, onButton)
        }
    }
}

@Composable
private fun DPad(onButton: ButtonHandler) {
    val key = 52.dp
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
private fun FaceButtons(onButton: ButtonHandler) {
    Box(modifier = Modifier.size(150.dp)) {
        PadButton("B", EmulatorButton.B, onButton, modifier = Modifier.align(Alignment.BottomStart))
        PadButton("A", EmulatorButton.A, onButton, modifier = Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun ShoulderButton(label: String, button: EmulatorButton, onButton: ButtonHandler) {
    PadButton(label, button, onButton, 96.dp, 40.dp, RoundedCornerShape(12.dp))
}

@Composable
private fun MenuButton(label: String, button: EmulatorButton, onButton: ButtonHandler) {
    PadButton(label, button, onButton, 80.dp, 32.dp, RoundedCornerShape(16.dp))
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
