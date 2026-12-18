package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameInfo
import com.sinjunyoung.omega.gamedb.Hangul
import com.sinjunyoung.omega.gamedb.Identification
import java.io.File

data class RomEntry(
    val file: File,
    val system: GameSystem,
    val archiveEntry: String? = null,
    val identification: Identification? = null,
    val customTitle: String? = null,
) {
    val key: String get() = file.path

    val info: GameInfo? get() = identification?.info

    val gameCode: String? get() = identification?.code

    val identified: Boolean get() = info != null

    val prefersIcon: Boolean get() = (system == GameSystem.NDS || system == GameSystem.N3DS || system == GameSystem.WIIU || system == GameSystem.VITA) && identification?.hasIcon == true

    val title: String get() = FolderGames.title(this)

    val displayTitle: String get() = customTitle ?: defaultTitle

    val defaultTitle: String
        get() {
            val embedded = identification?.embeddedTitle
            return info?.koreanTitle
                ?: embedded?.takeIf { Hangul.contains(it) }
                ?: info?.englishTitle
                ?: embedded
                ?: title
        }
}
