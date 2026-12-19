package com.sinjunyoung.omega.core.libretro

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
import com.sinjunyoung.omega.platform.CoreProfiles
import java.io.File

class LibretroCore(
    override val descriptor: CoreDescriptor,
    private val coreFile: File,
) : EmulatorCore {
    override var videoInfo: CoreVideoInfo? = null
        private set

    // Written on the lifecycle and emulation threads (load, unload), read on the UI thread (input,
    // surfaces): a call after unload must see it false and leave the native host alone
    @Volatile
    private var loaded = false
    private var pendingSurface: Surface? = null
    private var pendingSecondary: Surface? = null
    private val pendingCrops = HashMap<Int, FloatArray>()
    private val pendingPlacements = HashMap<Int, FloatArray>()
    private var pendingSplit = false

    override fun load(rom: File, systemDirectory: File, saveDirectory: File, options: Map<String, String>): Boolean {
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
        loaded = true
        pendingSurface?.let { LibretroNative.setSurface(it) }
        pendingSecondary?.let { LibretroNative.setSecondarySurface(it) }
        pendingCrops.forEach { (output, crop) -> LibretroNative.setCrop(output, crop[0], crop[1], crop[2], crop[3]) }
        pendingPlacements.forEach { (piece, rect) -> LibretroNative.setPlacement(piece, rect[0], rect[1], rect[2], rect[3]) }
        LibretroNative.setSplit(pendingSplit)
        return true
    }

    override fun attachSecondarySurface(surface: Surface?) {
        pendingSecondary = surface
        if (loaded) {
            LibretroNative.setSecondarySurface(surface)
        }
    }

    override fun setCrop(output: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        pendingCrops[output] = floatArrayOf(x0, y0, x1, y1)
        if (loaded) {
            LibretroNative.setCrop(output, x0, y0, x1, y1)
        }
    }

    override fun setPlacement(piece: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        pendingPlacements[piece] = floatArrayOf(x0, y0, x1, y1)
        if (loaded) {
            LibretroNative.setPlacement(piece, x0, y0, x1, y1)
        }
    }

    override fun setSplit(enabled: Boolean) {
        pendingSplit = enabled
        if (loaded) {
            LibretroNative.setSplit(enabled)
        }
    }

    override fun setOption(key: String, value: String) {
        LibretroNative.setOption(key, value)
    }

    override fun attachSurface(surface: Surface, width: Int, height: Int) {
        pendingSurface = surface
        if (loaded) {
            LibretroNative.setSurface(surface)
        }
    }

    override fun detachSurface() {
        pendingSurface = null
        if (loaded) {
            LibretroNative.setSurface(null)
        }
    }

    override fun runFrame() {
        if (loaded) {
            LibretroNative.runFrame()
        }
    }

    override fun aspectRatio(): Float =
        if (loaded) LibretroNative.aspectRatio().toFloat() else videoInfo?.aspectRatio ?: (4f / 3f)

    override fun discs(): DiscState? {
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

    override fun setDisc(index: Int): Boolean = loaded && LibretroNative.setDisk(index)

    override fun setPaused(paused: Boolean) {
        if (loaded) {
            LibretroNative.setPaused(paused)
        }
    }

    override fun reset() {
        if (loaded) {
            LibretroNative.reset()
        }
    }

    private val profile = CoreProfiles.of(descriptor.id)

    override fun setButton(port: Int, button: EmulatorButton, pressed: Boolean) {
        if (loaded) {
            LibretroNative.setButton(port, LibretroButtonMap.idOf(profile.buttonFor(button)), pressed)
        }
    }

    override fun setAnalog(port: Int, stick: Int, x: Float, y: Float) {
        if (loaded) {
            LibretroNative.setAnalog(port, stick, x, y)
        }
    }

    override fun setTouch(x: Float, y: Float, pressed: Boolean) {
        if (loaded) {
            LibretroNative.setPointer(x, y, pressed)
        }
    }

    override fun acceptsKeyboard(): Boolean = loaded && LibretroNative.acceptsKeyboard()

    override fun textInputRequested(): Boolean = loaded && LibretroNative.textInputRequested()

    override fun sendKey(down: Boolean, keycode: Int, character: Int) {
        if (loaded) {
            LibretroNative.keyboardEvent(down, keycode, character, 0)
        }
    }

    override fun saveState(): SavedState? = if (loaded) LibretroNative.serializeState().takeIf { it != 0L }?.let(::LibretroSavedState) else null

    override fun readState(file: File): SavedState? = LibretroSavedState.read(file)

    override fun loadState(state: SavedState): Boolean = loaded && state is LibretroSavedState && state.handle != 0L && LibretroNative.unserializeState(state.handle)

    override fun setFilter(filter: VideoFilter) {
        if (loaded) {
            LibretroNative.setFilter(filter.ordinal)
        }
    }

    override fun setSourceScale(scale: Int) {
        if (loaded) {
            LibretroNative.setSourceScale(scale)
        }
    }

    override fun setShader(shader: LoadedShader?) {
        if (!loaded) {
            return
        }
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

    override fun setShaderParameter(name: String, value: Float) {
        if (loaded) {
            LibretroNative.setShaderParameter(name, value)
        }
    }

    override fun shaderState(): Int = if (loaded) LibretroNative.shaderState() else 0

    override fun shaderError(): String? = if (loaded) LibretroNative.shaderError() else null

    override fun setFastForward(multiplier: Int) {
        if (loaded) {
            LibretroNative.setFastForward(multiplier)
        }
    }

    override fun setAudioTempo(tempo: Double) {
        if (loaded) {
            LibretroNative.setAudioTempo(tempo)
        }
    }

    override fun audioSeconds(): Double = if (loaded) LibretroNative.audioSeconds() else -1.0

    override fun frameRate(): Double = (if (loaded) LibretroNative.frameRate() else null)?.takeIf { it > 1.0 } ?: videoInfo?.frameRate ?: 60.0

    override fun gameFrames(): Long = if (loaded) LibretroNative.gameFrames() else 0L

    override fun redraw() {
        if (loaded) {
            LibretroNative.redraw()
        }
    }

    override fun releaseRenderer() {
        if (loaded) {
            LibretroNative.releaseRenderer()
        }
    }

    override fun captureFrame(): CapturedFrame? {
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
        if (loaded) {
            loaded = false
            if (owner === this) {
                owner = null
                LibretroNative.unload()
            }
        }
        pendingSurface = null
    }

    companion object {
        @Volatile
        private var owner: LibretroCore? = null

        /** Whether a core has a game loaded (read on [com.sinjunyoung.omega.emulation.CoreLifecycle], where loads run). */
        val anyLoaded: Boolean get() = owner != null
    }
}
