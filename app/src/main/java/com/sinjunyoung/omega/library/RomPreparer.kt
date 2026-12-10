package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.AppPaths
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class RomPreparer(private val paths: AppPaths) {
    fun prepare(rom: RomEntry): File {
        val entry = rom.archiveEntry ?: return rom.file
        paths.running.listFiles()?.forEach { it.delete() }
        val extension = entry.substringAfterLast('.', "")
        val target = File(paths.running, "${rom.title}.$extension")
        ZipFile(rom.file).use { zip ->
            val zipEntry = zip.getEntry(entry) ?: throw IOException("$entry not found in ${rom.file.name}")
            zip.getInputStream(zipEntry).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
        }
        return target
    }
}
