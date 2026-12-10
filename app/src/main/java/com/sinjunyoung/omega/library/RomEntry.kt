package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameInfo
import java.io.File

data class RomEntry(
    val file: File,
    val system: GameSystem,
    val archiveEntry: String? = null,
    val info: GameInfo? = null,
) {
    val title: String get() = file.nameWithoutExtension

    val displayTitle: String get() = info?.displayTitle ?: title
}
