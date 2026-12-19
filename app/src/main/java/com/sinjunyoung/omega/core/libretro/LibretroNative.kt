package com.sinjunyoung.omega.core.libretro

import android.view.Surface

/**
 * The native libretro host. Which thread may call what:
 *
 * - On the core thread ([com.sinjunyoung.omega.emulation.CoreThread]) only: everything that runs the core or reads
 *   what it runs on — loading and unloading, options, frames, pause, reset, the keyboard, save states, discs, the audio
 *   tempo, the frame rate and aspect, redraw and capture. The core and its callbacks run there, unlocked.
 * - From any thread: the surfaces and the screen layout (setSurface, setSecondarySurface, setCrop, setPlacement,
 *   setSplit), the video filter, source scale and shader (setFilter, setSourceScale, setShader, setShaderParameter,
 *   shaderState, shaderError), input (setButton, setAnalog, setPointer: atomics), acceptsKeyboard, textInputRequested,
 *   takeErrorMessage, gameFrames, the GPU driver calls and the state buffers (readState, writeState, freeState). These lock or are atomic
 *   in the host; [LibretroCore] makes sure none of them runs while [unload] frees the host.
 */
internal object LibretroNative {
    init {
        System.loadLibrary("omega_libretro")
    }

    external fun loadCore(corePath: String, systemDir: String, saveDir: String): Boolean

    external fun loadGame(romPath: String, sramPath: String): Boolean

    external fun getAvInfo(): DoubleArray

    external fun aspectRatio(): Double

    external fun setSecondarySurface(surface: Surface?)

    external fun setCrop(output: Int, x0: Float, y0: Float, x1: Float, y1: Float)

    external fun setPlacement(piece: Int, x0: Float, y0: Float, x1: Float, y1: Float)

    external fun setSplit(enabled: Boolean)

    external fun presetOption(key: String, value: String)

    external fun setOption(key: String, value: String)

    external fun diskInfo(): IntArray

    external fun diskLabel(index: Int): String?

    external fun setDisk(index: Int): Boolean

    external fun setSurface(surface: Surface?)

    external fun runFrame()

    external fun reset()

    external fun setPaused(paused: Boolean)

    external fun setButton(port: Int, id: Int, pressed: Boolean)

    external fun setAnalog(port: Int, stick: Int, x: Float, y: Float)

    external fun keyboardEvent(down: Boolean, keycode: Int, character: Int, modifiers: Int)

    external fun acceptsKeyboard(): Boolean

    external fun textInputRequested(): Boolean

    /** The error messages the core asked to show since the last call, UTF-8 bytes, or null */
    external fun takeErrorMessage(): ByteArray?

    external fun setPointer(x: Float, y: Float, pressed: Boolean)

    external fun serializeState(): Long

    external fun unserializeState(handle: Long): Boolean

    external fun writeState(handle: Long, path: String): Boolean

    external fun readState(path: String): Long

    external fun freeState(handle: Long)

    external fun setFilter(filter: Int)

    external fun setSourceScale(scale: Int)

    external fun setShader(
        sources: Array<String>?,
        passInts: IntArray,
        passFloats: FloatArray,
        aliases: Array<String>,
        lutNames: Array<String>,
        lutPixels: Array<IntArray>,
        lutInts: IntArray,
        parameterNames: Array<String>,
        parameterValues: FloatArray,
        finalFilter: Int,
        feedbackPass: Int,
    )

    external fun setShaderParameter(name: String, value: Float)

    external fun setGpuDriver(directory: String, library: String, hookDirectory: String, tempDirectory: String)

    external fun gpuDriverInfo(): String?

    external fun systemGpu(): String?

    external fun shaderState(): Int

    external fun shaderError(): String?

    external fun redraw()

    external fun releaseRenderer()

    external fun setFastForward(multiplier: Int)

    external fun setAudioTempo(tempo: Double)

    external fun setAudioLatency(milliseconds: Int)

    external fun audioSeconds(): Double

    /** The core's frame rate now: SET_SYSTEM_AV_INFO can change it after the load (a game switching to 50 Hz). */
    external fun frameRate(): Double

    external fun gameFrames(): Long

    external fun captureFrame(): IntArray?

    external fun unload()
}
