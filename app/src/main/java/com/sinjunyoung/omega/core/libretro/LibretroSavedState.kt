package com.sinjunyoung.omega.core.libretro

import com.sinjunyoung.omega.core.SavedState
import java.io.File

internal class LibretroSavedState(handle: Long) : SavedState {
    var handle: Long = handle
        private set

    override fun writeTo(file: File): Boolean = handle != 0L && LibretroNative.writeState(handle, file.absolutePath)

    @Synchronized
    override fun close() {
        if (handle != 0L) {
            LibretroNative.freeState(handle)
            handle = 0L
        }
    }

    companion object {
        fun read(file: File): LibretroSavedState? = LibretroNative.readState(file.absolutePath).takeIf { it != 0L }?.let(::LibretroSavedState)
    }
}
