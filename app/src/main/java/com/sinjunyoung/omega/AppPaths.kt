package com.sinjunyoung.omega

import android.content.Context
import java.io.File

class AppPaths(context: Context) {
    val root: File = context.filesDir
    private val cacheRoot: File = context.cacheDir
    val nativeLibraries: File = File(context.applicationInfo.nativeLibraryDir)

    val cores: File = directory(root, "cores")
    val coreBackups: File = directory(root, "cores/backup")
    val roms: File = directory(root, "roms")
    val saves: File = directory(root, "saves")
    val states: File = directory(root, "states")
    val system: File = directory(root, "system")
    val icons: File = directory(root, "icons")
    val thumbnails: File = directory(root, "thumbnails")
    val running: File = directory(cacheRoot, "running")

    private fun directory(base: File, name: String): File = File(base, name).apply { mkdirs() }
}
