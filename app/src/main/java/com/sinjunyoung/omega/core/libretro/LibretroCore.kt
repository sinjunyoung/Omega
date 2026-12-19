package com.sinjunyoung.omega.core.libretro

import android.util.Log
import android.view.Surface
import com.sinjunyoung.omega.shader.LoadedShader
import com.sinjunyoung.omega.core.CapturedFrame
import com.sinjunyoung.omega.core.CoreDescriptor
import com.sinjunyoung.omega.core.CoreVideoInfo
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.SavedState
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.CoreThread
import com.sinjunyoung.omega.platform.CoreProfiles
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * A libretro core, as LibretroNative's thread rules have it: the calls that run the core are made on the core thread
 * (a call from elsewhere is logged), and the calls allowed from any thread (surfaces, layout, video filter and shader,
 * input) hold [access] to read, so [unload] — which takes it to write after clearing [loaded] — waits for one in
 * progress and never frees the native host under it. The wait is that call's length, never the unload's.
 */
class LibretroCore(
    override val descriptor: CoreDescriptor,
    private val coreFile: File,
) : EmulatorCore {
    override var videoInfo: CoreVideoInfo? = null
        private set

    @Volatile
    private var loaded = false
    private val access = ReentrantReadWriteLock()

    // Set from any thread before the load, applied by it; written and read under [access]
    private var pendingSurface: Surface? = null
    private var pendingSecondary: Surface? = null
    private val pendingCrops = HashMap<Int, FloatArray>()
    private val pendingPlacements = HashMap<Int, FloatArray>()
    private var pendingSplit = false

    override fun load(rom: File, systemDirectory: File, saveDirectory: File, options: Map<String, String>): Boolean {
        onCoreThread("load")
        options.forEach { (key, value) -> LibretroNative.presetOption(key, value) }
        if (!LibretroNative.loadCore(coreFile.path, systemDirectory.absolutePath, saveDirectory.absolutePath)) {
            return false
        }
        owner = this
        options.forEach { (key, value) -> LibretroNative.setOption(key, value) }
        val sram = File(saveDirectory, "${rom.nameWithoutExtension}.srm")
        if (!LibretroNative.loadGame(rom.absolutePath, sram.absolutePath)) {
            if (owner === this) {
                owner = null
                LibretroNative.unload()
            }
            return false
        }
        val info = LibretroNative.getAvInfo()
        videoInfo = CoreVideoInfo(
            baseWidth = info[0].toInt(),
            baseHeight = info[1].toInt(),
            aspectRatio = info[2].toFloat(),
            frameRate = info[3].takeIf { it > 0 } ?: 60.0,
            sampleRate = info[4],
        )
        access.write {
            loaded = true
            pendingSurface?.let { LibretroNative.setSurface(it) }
            pendingSecondary?.let { LibretroNative.setSecondarySurface(it) }
            pendingCrops.forEach { (output, crop) -> LibretroNative.setCrop(output, crop[0], crop[1], crop[2], crop[3]) }
            pendingPlacements.forEach { (piece, rect) -> LibretroNative.setPlacement(piece, rect[0], rect[1], rect[2], rect[3]) }
            LibretroNative.setSplit(pendingSplit)
        }
        return true
    }

    // From any thread

    override fun attachSecondarySurface(surface: Surface?) = anyThread {
        pendingSecondary = surface
        if (loaded) {
            LibretroNative.setSecondarySurface(surface)
        }
    }

    override fun setCrop(output: Int, x0: Float, y0: Float, x1: Float, y1: Float) = anyThread {
        pendingCrops[output] = floatArrayOf(x0, y0, x1, y1)
        if (loaded) {
            LibretroNative.setCrop(output, x0, y0, x1, y1)
        }
    }

    override fun setPlacement(piece: Int, x0: Float, y0: Float, x1: Float, y1: Float) = anyThread {
        pendingPlacements[piece] = floatArrayOf(x0, y0, x1, y1)
        if (loaded) {
            LibretroNative.setPlacement(piece, x0, y0, x1, y1)
        }
    }

    override fun setSplit(enabled: Boolean) = anyThread {
        pendingSplit = enabled
        if (loaded) {
            LibretroNative.setSplit(enabled)
        }
    }

    override fun attachSurface(surface: Surface, width: Int, height: Int) = anyThread {
        pendingSurface = surface
        if (loaded) {
            LibretroNative.setSurface(surface)
        }
    }

    override fun detachSurface() = anyThread {
        pendingSurface = null
        if (loaded) {
            LibretroNative.setSurface(null)
        }
    }

    private val profile = CoreProfiles.of(descriptor.id)

    override fun setButton(port: Int, button: EmulatorButton, pressed: Boolean) = ifLoaded(Unit) {
        LibretroNative.setButton(port, LibretroButtonMap.idOf(profile.buttonFor(button)), pressed)
    }

    override fun setAnalog(port: Int, stick: Int, x: Float, y: Float) = ifLoaded(Unit) {
        LibretroNative.setAnalog(port, stick, x, y)
    }

    override fun setTouch(x: Float, y: Float, pressed: Boolean) = ifLoaded(Unit) {
        LibretroNative.setPointer(x, y, pressed)
    }

    override fun acceptsKeyboard(): Boolean = ifLoaded(false) { LibretroNative.acceptsKeyboard() }

    override fun textInputRequested(): Boolean = ifLoaded(false) { LibretroNative.textInputRequested() }

    override fun setFilter(filter: VideoFilter) = ifLoaded(Unit) { LibretroNative.setFilter(filter.ordinal) }

    override fun setSourceScale(scale: Int) = ifLoaded(Unit) { LibretroNative.setSourceScale(scale) }

    override fun setShader(shader: LoadedShader?) = ifLoaded(Unit) {
        if (shader == null) {
            LibretroNative.setShader(null, IntArray(0), FloatArray(0), emptyArray(), emptyArray(), emptyArray(), IntArray(0), emptyArray(), FloatArray(0), -1, -1)
        } else {
            LibretroNative.setShader(
                shader.sources,
                shader.passInts,
                shader.passFloats,
                shader.aliases,
                shader.lutNames,
                shader.lutPixels,
                shader.lutInts,
                shader.parameterNames,
                shader.parameterValues,
                shader.preset.finalFilter,
                shader.preset.feedbackPass,
            )
        }
    }

    override fun setShaderParameter(name: String, value: Float) = ifLoaded(Unit) { LibretroNative.setShaderParameter(name, value) }

    override fun shaderState(): Int = ifLoaded(0) { LibretroNative.shaderState() }

    override fun shaderError(): String? = ifLoaded(null) { LibretroNative.shaderError() }

    override fun gameFrames(): Long = ifLoaded(0L) { LibretroNative.gameFrames() }

    override fun readState(file: File): SavedState? = LibretroSavedState.read(file)

    // On the core thread

    override fun setOption(key: String, value: String) {
        onCoreThread("setOption")
        LibretroNative.setOption(key, value)
    }

    override fun runFrame() {
        onCoreThread("runFrame")
        if (loaded) {
            LibretroNative.runFrame()
        }
    }

    override fun aspectRatio(): Float {
        onCoreThread("aspectRatio")
        return if (loaded) LibretroNative.aspectRatio().toFloat() else videoInfo?.aspectRatio ?: (4f / 3f)
    }

    override fun discs(): DiscState? {
        onCoreThread("discs")
        if (!loaded) {
            return null
        }
        val info = LibretroNative.diskInfo()
        val count = info.getOrElse(0) { 0 }
        if (count < 2) {
            return null
        }
        return DiscState(count, info.getOrElse(1) { 0 }, List(count) { LibretroNative.diskLabel(it) })
    }

    override fun setDisc(index: Int): Boolean {
        onCoreThread("setDisc")
        return loaded && LibretroNative.setDisk(index)
    }

    override fun setPaused(paused: Boolean) {
        onCoreThread("setPaused")
        if (loaded) {
            LibretroNative.setPaused(paused)
        }
    }

    override fun reset() {
        onCoreThread("reset")
        if (loaded) {
            LibretroNative.reset()
        }
    }

    override fun sendKey(down: Boolean, keycode: Int, character: Int) {
        onCoreThread("sendKey")
        if (loaded) {
            LibretroNative.keyboardEvent(down, keycode, character, 0)
        }
    }

    override fun saveState(): SavedState? {
        onCoreThread("saveState")
        return if (loaded) LibretroNative.serializeState().takeIf { it != 0L }?.let(::LibretroSavedState) else null
    }

    override fun loadState(state: SavedState): Boolean {
        onCoreThread("loadState")
        return loaded && state is LibretroSavedState && state.handle != 0L && LibretroNative.unserializeState(state.handle)
    }

    override fun setFastForward(multiplier: Int) {
        onCoreThread("setFastForward")
        if (loaded) {
            LibretroNative.setFastForward(multiplier)
        }
    }

    override fun setAudioTempo(tempo: Double) {
        onCoreThread("setAudioTempo")
        if (loaded) {
            LibretroNative.setAudioTempo(tempo)
        }
    }

    override fun audioSeconds(): Double {
        onCoreThread("audioSeconds")
        return if (loaded) LibretroNative.audioSeconds() else -1.0
    }

    override fun frameRate(): Double {
        onCoreThread("frameRate")
        return (if (loaded) LibretroNative.frameRate() else null)?.takeIf { it > 1.0 } ?: videoInfo?.frameRate ?: 60.0
    }

    override fun redraw() {
        onCoreThread("redraw")
        if (loaded) {
            LibretroNative.redraw()
        }
    }

    override fun releaseRenderer() {
        onCoreThread("releaseRenderer")
        if (loaded) {
            LibretroNative.releaseRenderer()
        }
    }

    override fun captureFrame(): CapturedFrame? {
        onCoreThread("captureFrame")
        if (!loaded) {
            return null
        }
        val data = LibretroNative.captureFrame() ?: return null
        val width = data[0]
        val height = data[1]
        if (width <= 0 || height <= 0) {
            return null
        }
        return CapturedFrame(width, height, data.copyOfRange(2, data.size))
    }

    override fun unload() {
        onCoreThread("unload")
        // Cleared under the write lock: a call from another thread already in sees it after it ends, a later one never
        // gets past [loaded]; the native unload itself runs unlocked, so the UI thread does not wait for it
        val wasLoaded = access.write {
            val was = loaded
            loaded = false
            pendingSurface = null
            was
        }
        if (wasLoaded && owner === this) {
            owner = null
            LibretroNative.unload()
        }
    }

    private inline fun anyThread(block: () -> Unit) = access.read(block)

    private inline fun <T> ifLoaded(default: T, block: () -> T): T = access.read { if (loaded) block() else default }

    private fun onCoreThread(call: String) {
        if (!CoreThread.isCurrent && warned.add(call)) {
            Log.e(TAG, "$call called on ${Thread.currentThread().name}, not the core thread", IllegalStateException(call))
        }
    }

    companion object {
        private const val TAG = "OmegaLibretro"

        /** The calls already logged as made off the core thread: each once, not every frame. */
        private val warned: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())

        @Volatile
        private var owner: LibretroCore? = null

        /** Whether a core has a game loaded (read on the core thread, where loads run). */
        val anyLoaded: Boolean get() = owner != null
    }
}
