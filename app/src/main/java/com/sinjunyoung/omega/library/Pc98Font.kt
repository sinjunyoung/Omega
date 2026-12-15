package com.sinjunyoung.omega.library

import java.io.File

class Pc98Font(system: File) {
    private val directory = File(system, "np2kai")
    private val active = File(directory, FONT)
    private val original = File(directory, "font.original.bmp")
    private val marker = File(directory, "font.game")

    fun select(gameFolder: File?) {
        val gameFont = gameFolder?.let(::findFont)
        if (gameFont != null) {
            useGameFont(gameFont)
        } else {
            restore()
        }
    }

    private fun findFont(gameFolder: File): File? {
        val folder = gameFolder.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("np2kai", ignoreCase = true) }
        return folder?.listFiles()?.firstOrNull { it.isFile && it.name.equals(FONT, ignoreCase = true) }
    }

    private fun useGameFont(gameFont: File) {
        directory.mkdirs()
        if (!marker.isFile && active.isFile) {
            original.delete()
            active.renameTo(original)
        }
        gameFont.copyTo(active, overwrite = true)
        marker.writeText(gameFont.path)
    }

    private fun restore() {
        if (!marker.isFile) {
            return
        }
        active.delete()
        if (original.isFile) {
            original.renameTo(active)
        }
        marker.delete()
    }

    private companion object {
        const val FONT = "font.bmp"
    }
}
