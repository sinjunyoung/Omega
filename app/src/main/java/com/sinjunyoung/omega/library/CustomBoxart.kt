package com.sinjunyoung.omega.library

import android.graphics.Bitmap
import com.sinjunyoung.omega.core.CapturedFrame
import java.io.File

object CustomBoxart {
    const val FOLDER = "boxart"

    fun file(userRoot: File, rom: RomEntry): File =
        File(File(File(userRoot, FOLDER), rom.system.name), "${sanitize(FolderGames.title(rom))}.png")

    fun find(userRoot: File, rom: RomEntry): File? = file(userRoot, rom).takeIf { it.isFile }

    fun save(userRoot: File, rom: RomEntry, frame: CapturedFrame): Boolean {
        val target = file(userRoot, rom)
        val directory = target.parentFile ?: return false
        if (!directory.isDirectory && !directory.mkdirs()) {
            return false
        }
        val temporary = File(directory, "${target.name}.tmp")
        return runCatching {
            temporary.outputStream().use { frame.toBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) } &&
                (!target.exists() || target.delete()) &&
                temporary.renameTo(target)
        }.getOrDefault(false).also { if (!it) temporary.delete() }
    }

    private fun sanitize(title: String): String =
        title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "_" }
}
