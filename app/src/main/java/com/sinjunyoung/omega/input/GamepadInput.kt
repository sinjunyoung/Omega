package com.sinjunyoung.omega.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.sinjunyoung.omega.core.EmulatorButton
import kotlin.math.abs
import kotlin.math.max

object GamepadInput {
    interface Sink {
        fun onButton(button: EmulatorButton, pressed: Boolean)

        fun onAnalog(stick: Int, x: Float, y: Float)
    }

    private const val DIGITAL_THRESHOLD = 0.5f

    private val buttons = EmulatorButton.entries
    private val keyPressed = BooleanArray(buttons.size)
    private val axisPressed = BooleanArray(buttons.size)
    private val emitted = BooleanArray(buttons.size)

    private var sink: Sink? = null

    fun attach(sink: Sink) {
        this.sink = sink
    }

    fun detach(sink: Sink) {
        if (this.sink === sink) {
            releaseAll()
            this.sink = null
        }
    }

    fun handleKey(event: KeyEvent): Boolean {
        val target = sink ?: return false
        val button = GamepadMapper.buttonFor(event.keyCode) ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> keyPressed[button.ordinal] = true
            KeyEvent.ACTION_UP -> keyPressed[button.ordinal] = false
            else -> return true
        }
        publish(target)
        return true
    }

    fun handleMotion(event: MotionEvent): Boolean {
        val target = sink ?: return false
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.action != MotionEvent.ACTION_MOVE) {
            return false
        }

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val leftX = centered(event, MotionEvent.AXIS_X)
        val leftY = centered(event, MotionEvent.AXIS_Y)
        val rightX = centered(event, MotionEvent.AXIS_Z)
        val rightY = centered(event, MotionEvent.AXIS_RZ)
        val leftTrigger = max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rightTrigger = max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS))

        target.onAnalog(0, leftX, leftY)
        target.onAnalog(1, rightX, rightY)

        axisPressed[EmulatorButton.Up.ordinal] = hatY < -DIGITAL_THRESHOLD || leftY < -DIGITAL_THRESHOLD
        axisPressed[EmulatorButton.Down.ordinal] = hatY > DIGITAL_THRESHOLD || leftY > DIGITAL_THRESHOLD
        axisPressed[EmulatorButton.Left.ordinal] = hatX < -DIGITAL_THRESHOLD || leftX < -DIGITAL_THRESHOLD
        axisPressed[EmulatorButton.Right.ordinal] = hatX > DIGITAL_THRESHOLD || leftX > DIGITAL_THRESHOLD
        axisPressed[EmulatorButton.L2.ordinal] = leftTrigger > DIGITAL_THRESHOLD
        axisPressed[EmulatorButton.R2.ordinal] = rightTrigger > DIGITAL_THRESHOLD

        publish(target)
        return true
    }

    private fun centered(event: MotionEvent, axis: Int): Float {
        val value = event.getAxisValue(axis)
        val flat = event.device?.getMotionRange(axis, event.source)?.flat ?: 0f
        return if (abs(value) > flat) value else 0f
    }

    private fun publish(target: Sink) {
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
        sink?.let { target ->
            publish(target)
            target.onAnalog(0, 0f, 0f)
            target.onAnalog(1, 0f, 0f)
        }
    }
}
