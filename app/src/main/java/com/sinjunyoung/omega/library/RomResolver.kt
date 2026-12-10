package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import java.io.File

object RomResolver {
    fun resolve(file: File): RomEntry? {
        if (!file.isFile) {
            return null
        }
        if (RomArchive.isArchive(file)) {
            val (entry, system) = RomArchive.findRom(file) ?: return null
            return RomEntry(file, system, entry)
        }
        val system = GameSystem.fromExtension(file.extension) ?: return null
        return RomEntry(file, system)
    }
}
