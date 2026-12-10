package com.sinjunyoung.omega.ui.game

import android.view.Surface
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.emulation.EmulationSession
import com.sinjunyoung.omega.input.GamepadInput

class GameHolder : GamepadInput.Sink {
    private var core: EmulatorCore? = null
    private var session: EmulationSession? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    fun attach(core: EmulatorCore) {
        this.core = core
        surface?.let { core.attachSurface(it, surfaceWidth, surfaceHeight) }
        session = EmulationSession(core).also { it.start() }
        GamepadInput.attach(this)
    }

    fun onSurfaceChanged(surface: Surface, width: Int, height: Int) {
        this.surface = surface
        surfaceWidth = width
        surfaceHeight = height
        core?.attachSurface(surface, width, height)
    }

    fun onSurfaceDestroyed() {
        surface = null
        core?.detachSurface()
    }

    fun setPaused(paused: Boolean) {
        session?.paused = paused
    }

    fun setButton(button: EmulatorButton, pressed: Boolean) {
        core?.setButton(0, button, pressed)
    }

    override fun onButton(button: EmulatorButton, pressed: Boolean) {
        setButton(button, pressed)
    }

    override fun onAnalog(stick: Int, x: Float, y: Float) {
        core?.setAnalog(0, stick, x, y)
    }

    fun release() {
        GamepadInput.detach(this)
        session?.stop()
        session = null
        core?.unload()
        core = null
    }
}
