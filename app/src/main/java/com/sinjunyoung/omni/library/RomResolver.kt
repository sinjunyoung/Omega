package com.sinjunyoung.omni.library

import com.sinjunyoung.omni.core.GameSystem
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
