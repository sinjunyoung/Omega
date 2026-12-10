package com.sinjunyoung.omega.library

import java.io.File
import java.security.MessageDigest

class IconStore(private val directory: File) {
    fun fileFor(romKey: String): File = File(directory, "${hash(romKey)}.png")

    fun save(romKey: String, data: ByteArray) {
        val target = fileFor(romKey)
        val temp = File(directory, "${target.name}.tmp")
        temp.writeBytes(data)
        temp.renameTo(target)
    }

    companion object {
        fun hash(value: String): String =
            MessageDigest.getInstance("MD5").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
