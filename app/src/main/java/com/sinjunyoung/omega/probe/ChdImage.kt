package com.sinjunyoung.omega.probe

import java.io.File
import java.io.IOException

object ChdNative {
    init {
        System.loadLibrary("omega_libretro")
    }

    external fun open(path: String): Long

    external fun readSector(handle: Long, lba: Int): ByteArray?

    external fun close(handle: Long)
}

class ChdImage(file: File) : DiscImage {
    private var handle: Long = ChdNative.open(file.path).also {
        if (it == 0L) {
            throw IOException("Cannot open ${file.name}")
        }
    }

    override fun sector(lba: Long): ByteArray? =
        if (handle == 0L || lba > Int.MAX_VALUE) null else ChdNative.readSector(handle, lba.toInt())

    override fun close() {
        if (handle != 0L) {
            ChdNative.close(handle)
            handle = 0L
        }
    }
}
