package com.sinjunyoung.omega.util

import java.io.File
import java.security.MessageDigest

/** Hex digests: [algorithm] is a [MessageDigest] name (MD5, SHA-1, SHA-256). */
object Digests {
    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun of(algorithm: String, bytes: ByteArray): ByteArray = MessageDigest.getInstance(algorithm).digest(bytes)

    fun hex(algorithm: String, bytes: ByteArray): String = hex(of(algorithm, bytes))

    fun hex(algorithm: String, text: String): String = hex(algorithm, text.toByteArray())

    /** Reads [file] in 64 KiB blocks. */
    fun hexOfFile(algorithm: String, file: File): String {
        val digest = MessageDigest.getInstance(algorithm)
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                digest.update(buffer, 0, read)
            }
        }
        return hex(digest.digest())
    }
}
