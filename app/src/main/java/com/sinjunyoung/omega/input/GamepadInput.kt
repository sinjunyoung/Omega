package com.sinjunyoung.omega.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.sinjunyoung.omega.core.EmulatorButton
import kotlin.math.abs

object GamepadInput {
    interface Sink {
        fun onButton(button: EmulatorButton, pressed: Boolean)

        fun onAnalog(stick: Int, x: Float, y: Float)

        fun onHotkey(control: InputControl)
    }

    private val buttons = EmulatorButton.entries
    private val keyPressed = BooleanArray(buttons.size)
    private val axisPressed = BooleanArray(buttons.size)
    private val emitted = BooleanArray(buttons.size)
    private val hotkeysByKey = mutableSetOf<InputControl>()
    private var hotkeysByAxis = emptySet<InputControl>()

    private var sink: Sink? = null

    @Volatile
    var bindings: InputBindings = InputBindings(InputBindings.automatic(null))

    var suspended = false
        private set

    fun attach(sink: Sink) {
        this.sink = sink
    }

    fun detach(sink: Sink) {
        if (this.sink === sink) {
            releaseAll()
            this.sink = null
        }
    }

    fun setSuspended(value: Boolean) {
        if (value && !suspended) {
            releaseAll()
        }
        suspended = value
    }

    fun controlsForKey(code: Int): List<InputControl> = bindings.controlsForKey(code)

    fun handleKey(event: KeyEvent): Boolean {
        val target = sink ?: return false
        if (suspended) {
            return false
        }
        val controls = bindings.controlsForKey(event.keyCode)
        if (controls.isEmpty()) {
            return false
        }
        val pressed = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return true
        }
        val before = heldHotkeys()
        for (control in controls) {
            val button = control.button
            if (button == null) {
                if (pressed) hotkeysByKey.add(control) else hotkeysByKey.remove(control)
            } else {
                keyPressed[button.ordinal] = pressed
            }
        }
        publish(target)
        fireHotkeys(target, before)
        return true
    }

    fun handleMotion(event: MotionEvent): Boolean {
        val target = sink ?: return false
        if (suspended) {
            return false
        }
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action != MotionEvent.ACTION_MOVE) {
            return false
        }

        target.onAnalog(0, centered(event, MotionEvent.AXIS_X), centered(event, MotionEvent.AXIS_Y))
        target.onAnalog(1, centered(event, MotionEvent.AXIS_Z), centered(event, MotionEvent.AXIS_RZ))

        axisPressed.fill(false)
        val before = heldHotkeys()
        val held = mutableSetOf<InputControl>()
        for ((input, control) in bindings.axes) {
            if (!input.isPressed(event)) {
                continue
            }
            val button = control.button
            if (button == null) {
                held.add(control)
            } else {
                axisPressed[button.ordinal] = true
            }
        }
        hotkeysByAxis = held

        publish(target)
        fireHotkeys(target, before)
        return true
    }

    private fun heldHotkeys(): Set<InputControl> = hotkeysByKey + hotkeysByAxis

    private fun fireHotkeys(target: Sink, before: Set<InputControl>) {
        val after = heldHotkeys()
        for (control in after - before) {
            if (control != InputControl.Menu) {
                target.onHotkey(control)
            }
        }
        if (InputControl.Menu in before && InputControl.Menu !in after) {
            target.onHotkey(InputControl.Menu)
        }
    }

    private fun centered(event: MotionEvent, axis: Int): Float {
        val value = event.getAxisValue(axis)
        val flat = event.device?.getMotionRange(axis, event.source)?.flat ?: 0f
        return if (abs(value) > flat) value else 0f
    }

    private fun publish(target: Sink) {
        val select = keyPressed[EmulatorButton.Select.ordinal] || axisPressed[EmulatorButton.Select.ordinal]
        val start = keyPressed[EmulatorButton.Start.ordinal] || axisPressed[EmulatorButton.Start.ordinal]
        if (select && start) {
            keyPressed.fill(false)
            axisPressed.fill(false)
            for (button in buttons) {
                if (emitted[button.ordinal]) {
                    emitted[button.ordinal] = false
                    target.onButton(button, false)
                }
            }
            target.onHotkey(InputControl.Menu)
            return
        }
        for (button in buttons) {
            val index = button.ordinal
            val pressed = keyPressed[index] || axisPressed[index]
            if (pressed != emitted[index]) {
                emitted[index] = pressed
                target.onButton(button, pressed)
            }
        }
    }

    private fun releaseAll() {
        keyPressed.fill(false)
        axisPressed.fill(false)
        hotkeysByKey.clear()
        hotkeysByAxis = emptySet()
        sink?.let { target ->
            publish(target)
            target.onAnalog(0, 0f, 0f)
            target.onAnalog(1, 0f, 0f)
        }
    }
}
