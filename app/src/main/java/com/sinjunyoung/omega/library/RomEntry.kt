package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import java.io.File

data class RomEntry(
    val file: File,
    val system: GameSystem,
    val archiveEntry: String? = null,
) {
    val title: String get() = file.nameWithoutExtension
}
