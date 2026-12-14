package com.sinjunyoung.omega.core

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

object BiosImporter {
    private const val MAX_SIZE = 32 * 1024 * 1024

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
                val bios = BiosCatalog.match(displayName(resolver, uri), md5(bytes)) ?: return@runCatching null
                val target = File(systemDir, bios.path)
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
                bios.fileName
            }.getOrNull()
        }.distinct()
    }

    private fun displayName(resolver: ContentResolver, uri: Uri): String =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
}
