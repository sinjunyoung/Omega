package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

object RomArchive {
    private val archiveExtensions = setOf("zip")

    fun isArchive(file: File): Boolean = file.extension.lowercase() in archiveExtensions

    fun isArchiveName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in archiveExtensions

    fun findRom(archive: File): Pair<String, GameSystem>? = try {
        ZipFile(archive).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory }
                .mapNotNull { entry ->
                    val extension = entry.name.substringAfterLast('/').substringAfterLast('.', "")
                    GameSystem.fromExtension(extension)?.let { entry.name to it }
                }
                .firstOrNull()
        }
    } catch (e: IOException) {
        null
    }

    fun extract(archive: File, entryName: String, destination: File) {
        ZipFile(archive).use { zip ->
            val entry = zip.getEntry(entryName) ?: throw IOException("$entryName not found in ${archive.name}")
            zip.getInputStream(entry).use { input ->
                destination.outputStream().use { input.copyTo(it) }
            }
        }
    }
}
