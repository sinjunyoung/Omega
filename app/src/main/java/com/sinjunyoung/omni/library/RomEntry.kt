package com.sinjunyoung.omni.library

import com.sinjunyoung.omni.core.GameSystem
import java.io.File

data class RomEntry(
    val file: File,
    val system: GameSystem,
    val archiveEntry: String? = null,
) {
    val title: String get() = file.nameWithoutExtension
}
