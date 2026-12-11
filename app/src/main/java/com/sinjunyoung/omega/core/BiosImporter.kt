package com.sinjunyoung.omega.core

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

object BiosImporter {
    private const val MAX_SIZE = 4 * 1024 * 1024

    private val KNOWN = mapOf(
        "8dd7d5296a650fac7319bce665a6a53c" to "scph5500.bin",
        "490f666e1afb15b7362b406ed1cea246" to "scph5501.bin",
        "32736f17079d0b2b7024407c39bd3050" to "scph5502.bin",
        "924e392ed05558ffdb115408c263dccf" to "scph1001.bin",
        "1e68c231d0896b7eadcad1d7d8e76129" to "scph7001.bin",
        "6e3735ff4c7dc899ee98981385f6f3d0" to "scph101.bin",
    )

    suspend fun import(resolver: ContentResolver, uris: List<Uri>, systemDir: File): List<String> = withContext(Dispatchers.IO) {
        uris.mapNotNull { uri ->
            runCatching {
                val bytes = resolver.openInputStream(uri)?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        if (output.size() > MAX_SIZE) return@runCatching null
                    }
                    output.toByteArray()
                } ?: return@runCatching null
                val name = KNOWN[md5(bytes)] ?: return@runCatching null
                systemDir.mkdirs()
                File(systemDir, name).writeBytes(bytes)
                name
            }.getOrNull()
        }.distinct()
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
}
