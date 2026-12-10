package com.sinjunyoung.omni

import android.content.Context
import java.io.File

class AppPaths(context: Context) {
    private val root: File = context.filesDir

    val cores: File = directory("cores")
    val coreBackups: File = directory("cores/backup")
    val roms: File = directory("roms")
    val saves: File = directory("saves")
    val states: File = directory("states")
    val system: File = directory("system")

    private fun directory(name: String): File = File(root, name).apply { mkdirs() }
}
