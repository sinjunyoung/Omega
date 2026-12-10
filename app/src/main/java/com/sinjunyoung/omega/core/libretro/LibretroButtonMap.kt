package com.sinjunyoung.omega.core.libretro

import com.sinjunyoung.omega.core.EmulatorButton

internal object LibretroButtonMap {
    fun idOf(button: EmulatorButton): Int = when (button) {
        EmulatorButton.B -> 0
        EmulatorButton.Y -> 1
        EmulatorButton.Select -> 2
        EmulatorButton.Start -> 3
        EmulatorButton.Up -> 4
        EmulatorButton.Down -> 5
        EmulatorButton.Left -> 6
        EmulatorButton.Right -> 7
        EmulatorButton.A -> 8
        EmulatorButton.X -> 9
        EmulatorButton.L -> 10
        EmulatorButton.R -> 11
        EmulatorButton.L2 -> 12
        EmulatorButton.R2 -> 13
        EmulatorButton.L3 -> 14
        EmulatorButton.R3 -> 15
    }
}
