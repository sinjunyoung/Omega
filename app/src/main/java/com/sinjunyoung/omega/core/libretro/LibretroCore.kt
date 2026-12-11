package com.sinjunyoung.omega.core.libretro

import android.view.Surface
import com.sinjunyoung.omega.core.CapturedFrame
import com.sinjunyoung.omega.core.CoreDescriptor
import com.sinjunyoung.omega.core.CoreVideoInfo
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.VideoFilter
import java.io.File

class LibretroCore(
    override val descriptor: CoreDescriptor,
    private val coreFile: File,
) : EmulatorCore {
    override var videoInfo: CoreVideoInfo? = null
        private set

    private var loaded = false
    private var pendingSurface: Surface? = null

    override fun load(rom: File, systemDirectory: File, saveDirectory: File): Boolean {
        if (!LibretroNative.loadCore(coreFile.absolutePath, systemDirectory.absolutePath, saveDirectory.absolutePath)) {
            return false
        }
        val sram = File(saveDirectory, "${rom.nameWithoutExtension}.srm")
        if (!LibretroNative.loadGame(rom.absolutePath, sram.absolutePath)) {
            LibretroNative.unload()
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
        return true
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

    override fun setButton(port: Int, button: EmulatorButton, pressed: Boolean) {
        LibretroNative.setButton(port, LibretroButtonMap.idOf(button), pressed)
    }

    override fun setAnalog(port: Int, stick: Int, x: Float, y: Float) {
        LibretroNative.setAnalog(port, stick, x, y)
    }

    override fun setTouch(x: Float, y: Float, pressed: Boolean) {
        LibretroNative.setPointer(x, y, pressed)
    }

    override fun saveState(): ByteArray? = if (loaded) LibretroNative.serialize() else null

    override fun loadState(data: ByteArray): Boolean = loaded && LibretroNative.unserialize(data)

    override fun setFilter(filter: VideoFilter) {
        if (loaded) {
            LibretroNative.setFilter(filter.ordinal)
        }
    }

    override fun setFastForward(multiplier: Int) {
        if (loaded) {
            LibretroNative.setFastForward(multiplier)
        }
    }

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
            LibretroNative.unload()
        }
        pendingSurface = null
    }
}
