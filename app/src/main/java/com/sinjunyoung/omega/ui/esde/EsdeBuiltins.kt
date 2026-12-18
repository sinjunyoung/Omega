package com.sinjunyoung.omega.ui.esde

import android.content.Context
import java.io.File

/** ES-DE's own graphics that themes fall back on (the badge icons), copied out of the APK so they load like theme files. */
object EsdeBuiltins {
    private const val ASSETS = "esde"
    private val files = listOf("badge_favorite.svg", "badge_altemulator.svg")

    fun directory(context: Context): File {
        val directory = File(context.filesDir, ASSETS)
        directory.mkdirs()
        for (name in files) {
            val target = File(directory, name)
            if (target.isFile && target.length() > 0) {
                continue
            }
            runCatching {
                context.assets.open("$ASSETS/$name").use { input ->
                    val temp = File(directory, "$name.tmp")
                    temp.outputStream().use { input.copyTo(it) }
                    temp.renameTo(target)
                }
            }
        }
        return directory
    }
}
