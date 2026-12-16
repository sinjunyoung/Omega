package com.sinjunyoung.omega.input

import com.sinjunyoung.omega.core.EmulatorButton

enum class InputControl(val button: EmulatorButton?, val combo: Boolean = false) {
    Up(EmulatorButton.Up),
    Down(EmulatorButton.Down),
    Left(EmulatorButton.Left),
    Right(EmulatorButton.Right),
    A(EmulatorButton.A),
    B(EmulatorButton.B),
    X(EmulatorButton.X),
    Y(EmulatorButton.Y),
    L(EmulatorButton.L),
    R(EmulatorButton.R),
    L2(EmulatorButton.L2),
    R2(EmulatorButton.R2),
    L3(EmulatorButton.L3),
    R3(EmulatorButton.R3),
    Start(EmulatorButton.Start),
    Select(EmulatorButton.Select),
    Menu(null),
    SwapScreens(null),
    Hotkey(null, true),
    Quit(null, true),
    SaveState(null, true),
    LoadState(null, true),
    SlotPrevious(null, true),
    SlotNext(null, true),
    FastForward(null, true),
    ;

    companion object {
        fun of(name: String): InputControl? = entries.firstOrNull { it.name == name }

        fun of(button: EmulatorButton): InputControl = entries.first { it.button == button }
    }
}
