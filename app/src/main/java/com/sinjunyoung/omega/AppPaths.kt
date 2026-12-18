package com.sinjunyoung.omega

import android.content.Context
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.storage.UserStorage
import java.io.File

class AppPaths(context: Context) {
    val root: File = context.filesDir
    private val cacheRoot: File = context.cacheDir
    val userRoot: File = UserStorage.root(context)

    val cores: File = directory(root, "cores")
    val coreBackups: File = directory(root, "cores/backup")
    val roms: File = directory(userRoot, "roms")
    val legacyRoms: File = File(root, "roms")
    val saves: File = directory(userRoot, "saves")
    val states: File = directory(userRoot, "states")
    val system: File = directory(userRoot, "system")

    /** Omega's own records kept with the user's data: the play database ([com.sinjunyoung.omega.home.PlayStatsStore]) and the scanned games ([com.sinjunyoung.omega.library.RomMetadataStore]). */
    val data: File = directory(userRoot, "data")
    val themes: File = directory(userRoot, ThemeCatalog.FOLDER)
    val icons: File = directory(root, "icons")
    val thumbnails: File = directory(root, "thumbnails")
    val running: File = directory(cacheRoot, "running")

    /** Copies of network files that are not read in place: folder games and box art. */
    val network: File = directory(cacheRoot, "network")

    private fun directory(base: File, name: String): File = File(base, name).apply { mkdirs() }
}
