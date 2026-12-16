package com.sinjunyoung.omega.ui.game

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.KeyboardCodes
import com.sinjunyoung.omega.emulation.EmulationSession

class KeyboardFeed(private val core: () -> EmulatorCore?, private val session: () -> EmulationSession?) {
    private sealed interface Step {
        data class Key(val keycode: Int) : Step
        data class Text(val codePoints: IntArray) : Step
    }

    private val handler = Handler(Looper.getMainLooper())
    private val steps = ArrayDeque<Step>()
    private var running = false
    private var mirrored = IntArray(0)

    fun reset() {
        steps.clear()
        mirrored = IntArray(0)
    }

    fun sync(text: String) {
        val target = text.codePoints().toArray()
        var common = 0
        while (common < mirrored.size && common < target.size && mirrored[common] == target[common]) {
            common++
        }
        repeat(mirrored.size - common) { steps.addLast(Step.Key(KeyboardCodes.BACKSPACE)) }
        if (common < target.size) {
            steps.addLast(Step.Text(target.copyOfRange(common, target.size)))
        }
        Log.d(TAG, "sync '$text' erase=${mirrored.size - common} add=${target.size - common}")
        mirrored = target
        pump()
    }

    fun press(keycode: Int) {
        steps.addLast(Step.Key(keycode))
        pump()
    }

    private fun pump() {
        if (running) {
            return
        }
        val step = steps.removeFirstOrNull() ?: return
        val target = core() ?: return
        val emulation = session() ?: return
        running = true
        when (step) {
            is Step.Key -> {
                emulation.post { target.sendKey(true, step.keycode, 0) }
                handler.postDelayed({ emulation.post { target.sendKey(false, step.keycode, 0) } }, HOLD_MS)
            }
            is Step.Text -> {
                val textMode = target.textInputRequested()
                emulation.post {
                    step.codePoints.forEach { target.sendKey(true, if (textMode) KeyboardCodes.UNKNOWN else KeyboardCodes.forCharacter(it), it) }
                }
                handler.postDelayed({
                    emulation.post { step.codePoints.forEach { target.sendKey(false, if (textMode) KeyboardCodes.UNKNOWN else KeyboardCodes.forCharacter(it), 0) } }
                }, HOLD_MS)
            }
        }
        handler.postDelayed({
            running = false
            pump()
        }, STEP_MS)
    }

    private companion object {
        const val TAG = "OmegaKeyboard"
        const val HOLD_MS = 60L
        const val STEP_MS = 120L
    }
}
