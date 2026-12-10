package com.sinjunyoung.omega

import android.content.Context
import java.io.File

class AppPaths(context: Context) {
    private val root: File = context.filesDir
    private val cacheRoot: File = context.cacheDir

    val cores: File = directory(root, "cores")
    val coreBackups: File = directory(root, "cores/backup")
    val roms: File = directory(root, "roms")
    val saves: File = directory(root, "saves")
    val states: File = directory(root, "states")
    val system: File = directory(root, "system")
    val running: File = directory(cacheRoot, "running")

    private fun directory(base: File, name: String): File = File(base, name).apply { mkdirs() }
}
