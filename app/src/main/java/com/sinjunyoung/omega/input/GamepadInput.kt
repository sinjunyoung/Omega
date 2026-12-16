package com.sinjunyoung.omega.input

import android.os.Handler
import android.os.Looper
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

    private enum class Enabler { Idle, Pending, Forwarded, Consumed }

    private const val ENABLER_HOLD_MS = 500L
    private const val TAP_MS = 80L

    private val buttons = EmulatorButton.entries
    private val emitted = BooleanArray(buttons.size)
    private val held = LinkedHashSet<PhysicalInput>()
    private val swallowed = HashSet<PhysicalInput>()
    private val tapping = HashSet<PhysicalInput>()
    private var appHeld = emptySet<InputControl>()
    private var enabler = Enabler.Idle
    private var menuCombo = false

    private val handler = Handler(Looper.getMainLooper())
    private val forwardEnabler = Runnable {
        if (enabler == Enabler.Pending) {
            enabler = Enabler.Forwarded
            sink?.let(::publish)
        }
    }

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
        val input = PhysicalInput.Key(event.keyCode)
        if (!bindings.isBound(input)) {
            return false
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> onInput(target, input, true)
            KeyEvent.ACTION_UP -> onInput(target, input, false)
        }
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

        for (axis in bindings.axes) {
            onInput(target, axis, axis.isPressed(event))
        }
        return true
    }

    private fun onInput(target: Sink, input: PhysicalInput, pressed: Boolean) {
        if (pressed) {
            if (!held.add(input)) return
        } else {
            if (!held.remove(input)) return
        }

        if (input in bindings.enablers) {
            onEnabler(target, input, pressed)
            return
        }

        if (!pressed && swallowed.remove(input)) {
            return
        }

        if (pressed && enablerHeld()) {
            val actions = bindings.actionsFor(input)
            if (actions.isNotEmpty()) {
                if (enabler == Enabler.Pending) {
                    handler.removeCallbacks(forwardEnabler)
                    enabler = Enabler.Consumed
                }
                val fresh = actions.filter { action -> bindings.table[action].orEmpty().none { it != input && it in swallowed } }
                swallowed.add(input)
                fresh.forEach(target::onHotkey)
                return
            }
        }

        if (pressed && enabler == Enabler.Pending) {
            handler.removeCallbacks(forwardEnabler)
            enabler = Enabler.Forwarded
        }
        publish(target)
    }

    private fun onEnabler(target: Sink, input: PhysicalInput, pressed: Boolean) {
        if (pressed) {
            if (enabler == Enabler.Idle) {
                enabler = Enabler.Pending
                handler.postDelayed(forwardEnabler, ENABLER_HOLD_MS)
            }
            publish(target)
            return
        }
        if (enablerHeld()) {
            publish(target)
            return
        }
        handler.removeCallbacks(forwardEnabler)
        val wasPending = enabler == Enabler.Pending
        enabler = Enabler.Idle
        if (wasPending) {
            tap(target, input)
        } else {
            publish(target)
        }
    }

    private fun tap(target: Sink, input: PhysicalInput) {
        tapping.add(input)
        publish(target)
        handler.postDelayed({
            if (tapping.remove(input)) {
                sink?.let(::publish)
            }
        }, TAP_MS)
    }

    private fun enablerHeld(): Boolean = held.any { it in bindings.enablers }

    private fun effective(): Set<PhysicalInput> {
        val result = LinkedHashSet(held)
        result.removeAll(swallowed)
        if (enabler == Enabler.Pending || enabler == Enabler.Consumed) {
            result.removeAll(bindings.enablers)
        }
        result.addAll(tapping)
        return result
    }

    private fun centered(event: MotionEvent, axis: Int): Float {
        val value = event.getAxisValue(axis)
        val flat = event.device?.getMotionRange(axis, event.source)?.flat ?: 0f
        return if (abs(value) > flat) value else 0f
    }

    private fun publish(target: Sink) {
        val pressed = BooleanArray(buttons.size)
        val app = mutableSetOf<InputControl>()
        for (input in effective()) {
            for (control in bindings.controlsFor(input)) {
                val button = control.button
                if (button == null) app.add(control) else pressed[button.ordinal] = true
            }
        }

        val combo = pressed[EmulatorButton.Select.ordinal] && pressed[EmulatorButton.Start.ordinal]
        if (combo) {
            pressed.fill(false)
        }
        for (button in buttons) {
            val index = button.ordinal
            if (pressed[index] != emitted[index]) {
                emitted[index] = pressed[index]
                target.onButton(button, pressed[index])
            }
        }
        if (combo && !menuCombo) {
            target.onHotkey(InputControl.Menu)
        }
        menuCombo = combo

        val before = appHeld
        appHeld = app
        for (control in app - before) {
            if (control != InputControl.Menu) {
                target.onHotkey(control)
            }
        }
        if (InputControl.Menu in before && InputControl.Menu !in app) {
            target.onHotkey(InputControl.Menu)
        }
    }

    private fun releaseAll() {
        handler.removeCallbacks(forwardEnabler)
        held.clear()
        swallowed.clear()
        tapping.clear()
        enabler = Enabler.Idle
        appHeld = emptySet()
        menuCombo = false
        sink?.let { target ->
            publish(target)
            target.onAnalog(0, 0f, 0f)
            target.onAnalog(1, 0f, 0f)
        }
    }
}
