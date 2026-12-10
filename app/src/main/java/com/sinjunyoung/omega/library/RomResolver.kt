package com.sinjunyoung.omega.library

import java.io.File

object RomResolver {
    fun resolve(file: File): RomEntry? {
        if (!file.isFile) {
            return null
        }
        val result = RomClassifier.classify(file) ?: return null
        return RomEntry(file, result.system, result.archiveEntry)
    }
}
