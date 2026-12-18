package com.sinjunyoung.omega.update

import android.content.Context
import com.sinjunyoung.omega.gamedb.GameDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipInputStream

class GameDbUpdater(private val context: Context) {
    val installedVersion: String? get() = GameDatabase.installedVersion(context)

    fun remoteVersion(): String = Http.getText(VERSION_URL).trim().ifEmpty { throw IOException("Empty game DB version") }

    suspend fun install(version: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val directory = GameDatabase.directory(context)
        val archive = File(directory, "download.zip.part")
        val extracted = File(directory, "gamedb-$version.sqlite.part")
        try {
            Http.download(ARCHIVE_URL, archive, onProgress)
            extract(archive, extracted)
            val digest = sha1(extracted).take(version.length)
            if (digest != version) {
                throw IOException("Game DB checksum mismatch: $digest != $version")
            }
            GameDatabase.install(context, extracted, version)
        } finally {
            archive.delete()
            extracted.delete()
        }
    }

    private fun extract(archive: File, destination: File) {
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && entry.name.substringAfterLast('/') == ENTRY) {
                    destination.outputStream().use { zip.copyTo(it) }
                    return
                }
            }
        }
        throw IOException("$ENTRY not found in the game DB archive")
    }

    private fun sha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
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
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val ENTRY = "gamedb.sqlite"
        const val BASE_URL = "https://github.com/sinjunyoung/Omega/releases/download/gamedb/"
        const val VERSION_URL = "${BASE_URL}gamedb${GameDatabase.SCHEMA}.version"
        const val ARCHIVE_URL = "${BASE_URL}gamedb${GameDatabase.SCHEMA}.sqlite.zip"
    }
}
