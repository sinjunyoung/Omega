package com.sinjunyoung.omega.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

object InputCapture {
    private const val PRESS = 0.7f
    private const val RELEASE = 0.3f

    private val AXES = intArrayOf(
        MotionEvent.AXIS_HAT_X,
        MotionEvent.AXIS_HAT_Y,
        MotionEvent.AXIS_X,
        MotionEvent.AXIS_Y,
        MotionEvent.AXIS_Z,
        MotionEvent.AXIS_RZ,
        MotionEvent.AXIS_LTRIGGER,
        MotionEvent.AXIS_RTRIGGER,
        MotionEvent.AXIS_BRAKE,
        MotionEvent.AXIS_GAS,
    )

    private val PASS_THROUGH = setOf(
        KeyEvent.KEYCODE_BACK,
        KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_APP_SWITCH,
    )

    private var listener: ((PhysicalInput) -> Unit)? = null
    private var pendingKey: Int? = null
    private var heldAxis: PhysicalInput.Axis? = null
    private var primed = false
    private val blockedAxes = HashSet<Int>()

    val active: Boolean get() = listener != null

    fun start(onCaptured: (PhysicalInput) -> Unit) {
        listener = onCaptured
        pendingKey = null
        heldAxis = null
        primed = false
        blockedAxes.clear()
    }

    fun stop() {
        listener = null
        pendingKey = null
        heldAxis = null
        blockedAxes.clear()
    }

    fun handleKey(event: KeyEvent): Boolean {
        val target = listener ?: return false
        if (event.keyCode in PASS_THROUGH) {
            return false
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) pendingKey = event.keyCode
            KeyEvent.ACTION_UP -> if (pendingKey == event.keyCode) {
                stop()
                target(PhysicalInput.Key(event.keyCode))
            }
        }
        return true
    }

    fun handleMotion(event: MotionEvent): Boolean {
        val target = listener ?: return false
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action != MotionEvent.ACTION_MOVE) {
            return false
        }
        if (!primed) {
            primed = true
            AXES.filter { abs(event.getAxisValue(it)) >= RELEASE }.forEach(blockedAxes::add)
            return true
        }
        val held = heldAxis
        if (held != null) {
            if (abs(event.getAxisValue(held.axis)) < RELEASE) {
                heldAxis = null
                if (pendingKey == null) {
                    stop()
                    target(held)
                }
            }
            return true
        }
        var best: PhysicalInput.Axis? = null
        var bestValue = PRESS
        for (axis in AXES) {
            val value = event.getAxisValue(axis)
            if (abs(value) < RELEASE) {
                blockedAxes.remove(axis)
                continue
            }
            if (axis in blockedAxes) {
                continue
            }
            if (abs(value) > bestValue) {
                bestValue = abs(value)
                best = PhysicalInput.Axis(axis, value > 0f)
            }
        }
        val chosen = best
        if (chosen != null) {
            heldAxis = chosen
            AXES.filter { it != chosen.axis && abs(event.getAxisValue(it)) >= RELEASE }.forEach(blockedAxes::add)
        }
        return true
    }
}
