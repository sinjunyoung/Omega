package com.sinjunyoung.omega.core

import android.view.Surface
import com.sinjunyoung.omega.shader.LoadedShader
import java.io.File

interface EmulatorCore {
    val descriptor: CoreDescriptor

    val videoInfo: CoreVideoInfo?

    fun load(rom: File, systemDirectory: File, saveDirectory: File, options: Map<String, String> = emptyMap()): Boolean

    fun attachSurface(surface: Surface, width: Int, height: Int)

    fun attachSecondarySurface(surface: Surface?)

    fun setCrop(output: Int, x0: Float, y0: Float, x1: Float, y1: Float)

    fun setPlacement(piece: Int, x0: Float, y0: Float, x1: Float, y1: Float)

    fun setSplit(enabled: Boolean)

    fun setOption(key: String, value: String)

    fun detachSurface()

    fun runFrame()

    fun aspectRatio(): Float

    fun discs(): DiscState?

    fun setDisc(index: Int): Boolean

    fun setPaused(paused: Boolean)

    fun reset()

    fun setButton(port: Int, button: EmulatorButton, pressed: Boolean)

    fun setAnalog(port: Int, stick: Int, x: Float, y: Float)

    fun setTouch(x: Float, y: Float, pressed: Boolean)

    fun acceptsKeyboard(): Boolean

    fun textInputRequested(): Boolean

    /** An error the core asked the player to see (a game's script error), once, or null */
    fun takeErrorMessage(): String?

    fun sendKey(down: Boolean, keycode: Int, character: Int)

    fun saveState(): SavedState?

    fun readState(file: File): SavedState?

    fun loadState(state: SavedState): Boolean

    fun setFilter(filter: VideoFilter)

    fun setSourceScale(scale: Int)

    fun setShader(shader: LoadedShader?)

    fun setShaderParameter(name: String, value: Float)

    fun shaderState(): Int

    fun shaderError(): String?

    fun setFastForward(multiplier: Int)

    fun setAudioTempo(tempo: Double)

    /** How much sound the output keeps queued, in milliseconds (the audio latency setting). */
    fun setAudioLatency(milliseconds: Int)

    fun audioSeconds(): Double

    /** The frames a second the game runs at now; it can differ from [videoInfo]'s, read at the load. */
    fun frameRate(): Double

    fun gameFrames(): Long

    fun redraw()

    fun releaseRenderer()

    fun captureFrame(): CapturedFrame?

    fun unload()
}
