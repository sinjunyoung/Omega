package com.sinjunyoung.omega.library

import java.io.File
import java.util.concurrent.ConcurrentHashMap

object LocalBoxart {
    private const val FOLDER = "boxart"
    private val extensions = setOf("png", "jpg", "jpeg", "webp")
    private val folders = ConcurrentHashMap<String, Index>()

    private class Index(val images: Map<String, File>?)

    fun clear() = folders.clear()

    fun hasFolder(rom: RomEntry): Boolean = index(rom)?.images != null

    fun find(rom: RomEntry): File? {
        val images = index(rom)?.images ?: return null
        return names(rom).firstNotNullOfOrNull { images[it] }
    }

    private fun names(rom: RomEntry): List<String> = listOfNotNull(
        rom.title,
        rom.file.nameWithoutExtension,
        rom.archiveEntry?.takeIf { rom.system.identifiable }?.substringAfterLast('/')?.substringBeforeLast('.'),
    ).map { it.lowercase() }.distinct()

    private fun index(rom: RomEntry): Index? {
        val container = (if (rom.system.identifiable) rom.file.parentFile else FolderGames.container(rom)) ?: return null
        return folders.getOrPut(container.path) { Index(read(container)) }
    }

    private fun read(container: File): Map<String, File>? {
        val folder = container.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(FOLDER, ignoreCase = true) } ?: return null
        return folder.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in extensions }
            .associateBy { it.nameWithoutExtension.lowercase() }
    }
}
