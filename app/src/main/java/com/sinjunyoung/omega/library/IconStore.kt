package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.util.Digests
import java.io.File

class IconStore(private val directory: File) {
    fun fileFor(romKey: String): File = File(directory, "${hash(romKey)}.png")

    fun save(romKey: String, data: ByteArray) {
        val target = fileFor(romKey)
        val temp = File(directory, "${target.name}.tmp")
        temp.writeBytes(data)
        temp.renameTo(target)
    }

    companion object {
        fun hash(value: String): String = Digests.hex("MD5", value)
    }
}
