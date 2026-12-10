package com.sinjunyoung.omega.input

import android.view.KeyEvent
import com.sinjunyoung.omega.core.EmulatorButton

object GamepadMapper {
    fun buttonFor(keyCode: Int): EmulatorButton? = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_UP -> EmulatorButton.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> EmulatorButton.Down
        KeyEvent.KEYCODE_DPAD_LEFT -> EmulatorButton.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> EmulatorButton.Right
        KeyEvent.KEYCODE_BUTTON_A -> EmulatorButton.B
        KeyEvent.KEYCODE_BUTTON_B -> EmulatorButton.A
        KeyEvent.KEYCODE_BUTTON_X -> EmulatorButton.Y
        KeyEvent.KEYCODE_BUTTON_Y -> EmulatorButton.X
        KeyEvent.KEYCODE_BUTTON_L1 -> EmulatorButton.L
        KeyEvent.KEYCODE_BUTTON_R1 -> EmulatorButton.R
        KeyEvent.KEYCODE_BUTTON_L2 -> EmulatorButton.L2
        KeyEvent.KEYCODE_BUTTON_R2 -> EmulatorButton.R2
        KeyEvent.KEYCODE_BUTTON_THUMBL -> EmulatorButton.L3
        KeyEvent.KEYCODE_BUTTON_THUMBR -> EmulatorButton.R3
        KeyEvent.KEYCODE_BUTTON_START -> EmulatorButton.Start
        KeyEvent.KEYCODE_BUTTON_SELECT -> EmulatorButton.Select
        else -> null
    }
}
