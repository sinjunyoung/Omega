package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.net.NetCache
import com.sinjunyoung.omega.net.Smb
import com.sinjunyoung.omega.net.SmbFile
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
        val image = names(rom).firstNotNullOfOrNull { images[it] } ?: return null
        // Images are decoded from a local path: one beside a game on a share is copied once, by
        // [prepare] during the scan or here off the main thread (no network I/O on it).
        val network = image as? SmbFile ?: return image
        val cache = Smb.cacheRoot() ?: return null
        return if (onMainThread()) NetCache.cachedFile(network, cache, BOXART_CACHE) else NetCache.copyFile(network, cache, BOXART_CACHE)
    }

    /** Reads the boxart folders of games on a share and copies their images, so the home screen finds them without network access. */
    fun prepare(roms: List<RomEntry>) {
        roms.filter { RomFiles.isNetwork(it.file) }.forEach { rom -> runCatching { find(rom) } }
    }

    private fun onMainThread(): Boolean = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()

    private const val BOXART_CACHE = "boxart"

    private fun names(rom: RomEntry): List<String> = listOfNotNull(
        rom.title,
        rom.file.nameWithoutExtension,
        rom.archiveEntry?.takeIf { rom.system.identifiable }?.substringAfterLast('/')?.substringBeforeLast('.'),
    ).map { it.lowercase() }.distinct()

    private fun index(rom: RomEntry): Index? {
        val container = FolderGames.container(rom) ?: return null
        if (onMainThread() && RomFiles.isNetwork(container)) {
            return folders[container.path]
        }
        return folders.getOrPut(container.path) { Index(read(container)) }
    }

    private fun read(container: File): Map<String, File>? {
        val folder = container.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(FOLDER, ignoreCase = true) } ?: return null
        return folder.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in extensions }
            .associateBy { it.nameWithoutExtension.lowercase() }
    }
}
