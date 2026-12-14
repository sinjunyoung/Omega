package com.sinjunyoung.omega.ui.controls

import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.input.PhysicalInput

@Composable
fun inputsLabel(inputs: List<PhysicalInput>): String? {
    if (inputs.isEmpty()) {
        return null
    }
    return inputs.map { inputLabel(it) }.distinct().joinToString(" · ")
}

@Composable
fun inputLabel(input: PhysicalInput): String = when (input) {
    is PhysicalInput.Key -> keyLabel(input.code)
    is PhysicalInput.Axis -> axisLabel(input)
}

@Composable
private fun keyLabel(code: Int): String = when (code) {
    KeyEvent.KEYCODE_DPAD_UP -> stringResource(R.string.controls_input_dpad, "↑")
    KeyEvent.KEYCODE_DPAD_DOWN -> stringResource(R.string.controls_input_dpad, "↓")
    KeyEvent.KEYCODE_DPAD_LEFT -> stringResource(R.string.controls_input_dpad, "←")
    KeyEvent.KEYCODE_DPAD_RIGHT -> stringResource(R.string.controls_input_dpad, "→")
    KeyEvent.KEYCODE_DPAD_CENTER -> "OK"
    KeyEvent.KEYCODE_BUTTON_THUMBL -> "L3"
    KeyEvent.KEYCODE_BUTTON_THUMBR -> "R3"
    KeyEvent.KEYCODE_BUTTON_MODE -> "HOME"
    else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").removePrefix("BUTTON_")
}

@Composable
private fun axisLabel(input: PhysicalInput.Axis): String {
    val vertical = input.axis == MotionEvent.AXIS_Y || input.axis == MotionEvent.AXIS_RZ || input.axis == MotionEvent.AXIS_HAT_Y
    val arrow = when {
        vertical && input.positive -> "↓"
        vertical -> "↑"
        input.positive -> "→"
        else -> "←"
    }
    return when (input.axis) {
        MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y -> stringResource(R.string.controls_input_dpad, arrow)
        MotionEvent.AXIS_X, MotionEvent.AXIS_Y -> stringResource(R.string.controls_input_left_stick, arrow)
        MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ -> stringResource(R.string.controls_input_right_stick, arrow)
        MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_BRAKE -> stringResource(R.string.controls_input_left_trigger)
        MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS -> stringResource(R.string.controls_input_right_trigger)
        else -> "${MotionEvent.axisToString(input.axis).removePrefix("AXIS_")} ${if (input.positive) "+" else "−"}"
    }
}
