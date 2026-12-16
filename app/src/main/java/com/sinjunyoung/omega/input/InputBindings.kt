package com.sinjunyoung.omega.input

import android.view.KeyEvent
import android.view.MotionEvent
import com.sinjunyoung.omega.core.GameSystem

class InputBindings(val table: Map<InputControl, List<PhysicalInput>>) {
    private val normal: Map<PhysicalInput, List<InputControl>> = index { !it.combo }
    private val combo: Map<PhysicalInput, List<InputControl>> = index { it.combo }

    val axes: Set<PhysicalInput.Axis> = (normal.keys + combo.keys).filterIsInstance<PhysicalInput.Axis>().toSet()

    val enablers: Set<PhysicalInput> = table[InputControl.Hotkey].orEmpty().toSet()

    fun controlsForKey(code: Int): List<InputControl> = normal[PhysicalInput.Key(code)].orEmpty()

    fun controlsFor(input: PhysicalInput): List<InputControl> = normal[input].orEmpty()

    fun actionsFor(input: PhysicalInput): List<InputControl> = combo[input].orEmpty().filter { it != InputControl.Hotkey }

    fun isBound(input: PhysicalInput): Boolean = input in normal || input in combo

    private fun index(include: (InputControl) -> Boolean): Map<PhysicalInput, List<InputControl>> =
        buildMap<PhysicalInput, MutableList<InputControl>> {
            for ((control, inputs) in table) {
                if (!include(control)) continue
                for (input in inputs) {
                    getOrPut(input) { mutableListOf() }.add(control)
                }
            }
        }

    companion object {
        fun automatic(system: GameSystem?): Map<InputControl, List<PhysicalInput>> {
            val stickAsDpad = system?.hasAnalogStick != true
            val dualScreen = system?.isDualScreen == true
            val thumbLeft = listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_THUMBL))
            fun dpad(key: Int, hat: Int, hatPositive: Boolean, stick: Int): List<PhysicalInput> = listOfNotNull(
                PhysicalInput.Key(key),
                PhysicalInput.Axis(hat, hatPositive),
                if (stickAsDpad) PhysicalInput.Axis(stick, hatPositive) else null,
            )
            return mapOf(
                InputControl.Up to dpad(KeyEvent.KEYCODE_DPAD_UP, MotionEvent.AXIS_HAT_Y, false, MotionEvent.AXIS_Y),
                InputControl.Down to dpad(KeyEvent.KEYCODE_DPAD_DOWN, MotionEvent.AXIS_HAT_Y, true, MotionEvent.AXIS_Y),
                InputControl.Left to dpad(KeyEvent.KEYCODE_DPAD_LEFT, MotionEvent.AXIS_HAT_X, false, MotionEvent.AXIS_X),
                InputControl.Right to dpad(KeyEvent.KEYCODE_DPAD_RIGHT, MotionEvent.AXIS_HAT_X, true, MotionEvent.AXIS_X),
                InputControl.A to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_B)),
                InputControl.B to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_A)),
                InputControl.X to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_Y)),
                InputControl.Y to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_X)),
                InputControl.L to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_L1)),
                InputControl.R to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_R1)),
                InputControl.L2 to listOf(
                    PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_L2),
                    PhysicalInput.Axis(MotionEvent.AXIS_LTRIGGER, true),
                    PhysicalInput.Axis(MotionEvent.AXIS_BRAKE, true),
                ),
                InputControl.R2 to listOf(
                    PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_R2),
                    PhysicalInput.Axis(MotionEvent.AXIS_RTRIGGER, true),
                    PhysicalInput.Axis(MotionEvent.AXIS_GAS, true),
                ),
                InputControl.L3 to if (dualScreen) emptyList() else thumbLeft,
                InputControl.R3 to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_THUMBR)),
                InputControl.Start to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_START)),
                InputControl.Select to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_SELECT)),
                InputControl.Menu to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_MODE)),
                InputControl.SwapScreens to if (dualScreen) thumbLeft else emptyList(),
                InputControl.Hotkey to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_SELECT)),
                InputControl.Quit to listOf(
                    PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_L2),
                    PhysicalInput.Axis(MotionEvent.AXIS_LTRIGGER, true),
                    PhysicalInput.Axis(MotionEvent.AXIS_BRAKE, true),
                ),
                InputControl.SaveState to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_R1)),
                InputControl.LoadState to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_L1)),
                InputControl.SlotPrevious to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_DPAD_LEFT), PhysicalInput.Axis(MotionEvent.AXIS_HAT_X, false)),
                InputControl.SlotNext to listOf(PhysicalInput.Key(KeyEvent.KEYCODE_DPAD_RIGHT), PhysicalInput.Axis(MotionEvent.AXIS_HAT_X, true)),
                InputControl.FastForward to listOf(
                    PhysicalInput.Key(KeyEvent.KEYCODE_BUTTON_R2),
                    PhysicalInput.Axis(MotionEvent.AXIS_RTRIGGER, true),
                    PhysicalInput.Axis(MotionEvent.AXIS_GAS, true),
                ),
            )
        }
    }
}
