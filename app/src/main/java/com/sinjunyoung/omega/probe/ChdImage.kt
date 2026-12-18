package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.net.NetFds
import java.io.File
import java.io.IOException

object ChdNative {
    init {
        System.loadLibrary("omega_libretro")
    }

    external fun open(path: String): Long

    /** Opens a CHD from [fd], which it takes over. */
    external fun openFd(fd: Int): Long

    external fun readSector(handle: Long, lba: Int): ByteArray?

    external fun close(handle: Long)
}

class ChdImage(file: File) : DiscImage {
    private var handle: Long = open(file).also {
        if (it == 0L) {
            throw IOException("Cannot open ${file.name}")
        }
    }

    // A CHD on a share is read by libchdr through a proxy fd, as its native code cannot open the path.
    private fun open(file: File): Long {
        if (!RomFiles.isNetwork(file)) {
            return ChdNative.open(file.path)
        }
        val fd = NetFds.open(file.path)
        return if (fd < 0) 0L else ChdNative.openFd(fd)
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
