package com.sinjunyoung.omni.ui.game

import android.view.Surface
import com.sinjunyoung.omni.core.EmulatorButton
import com.sinjunyoung.omni.core.EmulatorCore
import com.sinjunyoung.omni.emulation.EmulationSession

class GameHolder {
    private var core: EmulatorCore? = null
    private var session: EmulationSession? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    fun attach(core: EmulatorCore) {
        this.core = core
        surface?.let { core.attachSurface(it, surfaceWidth, surfaceHeight) }
        session = EmulationSession(core).also { it.start() }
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

    fun release() {
        session?.stop()
        session = null
        core?.unload()
        core = null
    }
}
