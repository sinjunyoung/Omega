package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.net.NetCache
import com.sinjunyoung.omega.net.Smb
import com.sinjunyoung.omega.net.SmbFile
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Media kept beside the games: a folder next to a game's file holds `<game file name>.<extension>` for that game, or
 * `<game file name><suffix>.<extension>` with one of the kind's [suffixes] (zelda.gba → zelda-video.mp4). The folder names,
 * suffixes and extensions of each kind are listed here alone, so a new one is one more entry; a game folder with several
 * of the folders (boxart and boxarts) uses them all, the first listed winning when both have the same game, and a file
 * named exactly after the game winning over a suffixed one.
 */
enum class LocalMediaKind(
    val folders: List<String>,
    val suffixes: List<String>,
    val extensions: Set<String>,
    internal val cacheFolder: String,
) {
    BOXART(listOf("boxart", "boxarts"), emptyList(), setOf("png", "jpg", "jpeg", "webp"), "boxart"),
    VIDEO(listOf("video", "videos"), listOf("-video"), setOf("mp4"), "video"),
    ;

    companion object {
        private val allFolders: Set<String> = entries.flatMap { it.folders }.toSet()

        /** A media folder isn't searched for games. */
        fun isMediaFolder(name: String): Boolean = name.lowercase() in allFolders
    }
}

/** Finds a game's [LocalMediaKind] file; the folders of a game folder are read once per scan. */
class LocalMedia(private val kind: LocalMediaKind) {
    private val folders = ConcurrentHashMap<String, Index>()

    private class Index(val files: Map<String, File>?)

    fun clear() = folders.clear()

    fun hasFolder(rom: RomEntry): Boolean = index(rom)?.files != null

    /**
     * The game's file as a local path. One beside a game on a share is copied once, by [prepare] during the scan (box art)
     * or off the main thread when it's first asked for; on the main thread only an existing copy is given.
     */
    fun find(rom: RomEntry): File? {
        val files = index(rom)?.files ?: return null
        val found = names(rom).firstNotNullOfOrNull { files[it] } ?: return null
        val network = found as? SmbFile ?: return found
        val cache = Smb.cacheRoot() ?: return null
        return if (onMainThread()) NetCache.cachedFile(network, cache, kind.cacheFolder) else NetCache.copyFile(network, cache, kind.cacheFolder)
    }

    /** Reads the media folders of games on a share; with [copy], copies their files too, so the home finds them without network access. */
    fun prepare(roms: List<RomEntry>, copy: Boolean) {
        roms.filter { RomFiles.isNetwork(it.file) }.forEach { rom -> runCatching { if (copy) find(rom) else index(rom) } }
    }

    private fun onMainThread(): Boolean = android.os.Looper.myLooper() == android.os.Looper.getMainLooper()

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
        val children = container.listFiles() ?: return null
        val found = kind.folders.mapNotNull { name -> children.firstOrNull { it.isDirectory && it.name.equals(name, ignoreCase = true) } }
        if (found.isEmpty()) {
            return null
        }
        val media = found.flatMap { folder -> folder.listFiles().orEmpty().filter { it.isFile && it.extension.lowercase() in kind.extensions } }
        // Each file goes in by its name and, with a suffix, by the name without it too: finding a game stays one lookup
        // per name however many suffixes there are. Exact names go in first, so they win.
        val files = LinkedHashMap<String, File>()
        media.forEach { files.putIfAbsent(it.nameWithoutExtension.lowercase(), it) }
        for (file in media) {
            val name = file.nameWithoutExtension.lowercase()
            kind.suffixes.firstOrNull { name.endsWith(it) && name.length > it.length }?.let { files.putIfAbsent(name.removeSuffix(it), file) }
        }
        return files
    }
}

/** Box art beside the games ([LocalMediaKind.BOXART]): used before any downloaded one. */
val LocalBoxart = LocalMedia(LocalMediaKind.BOXART)

/** Game videos beside the games ([LocalMediaKind.VIDEO]): what ES-DE themes play for the game. */
val LocalVideos = LocalMedia(LocalMediaKind.VIDEO)
