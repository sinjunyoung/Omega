package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.AppPaths
import java.io.File

class RomPreparer(private val paths: AppPaths) {
    fun prepare(rom: RomEntry): File {
        val entry = rom.archiveEntry ?: return rom.file
        paths.running.listFiles()?.forEach { it.delete() }
        val extension = entry.substringAfterLast('.', "")
        val target = File(paths.running, "${rom.title}.$extension")
        RomArchive.extract(rom.file, entry, target)
        return target
    }
}
