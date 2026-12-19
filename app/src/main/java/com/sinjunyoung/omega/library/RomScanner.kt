package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.Xbox360
import java.io.File

object RomScanner {
    /** [onUnreadable] hears of each folder that could not be listed (a share gone mid-walk, a card not mounted): its games are not here. */
    fun collect(roots: List<File>, excluded: List<File> = emptyList(), onDirectory: (File) -> Unit = {}, onUnreadable: (File) -> Unit = {}): List<File> {
        val visited = excluded.mapNotNullTo(HashSet()) { runCatching { it.canonicalPath }.getOrNull() }
        val result = ArrayList<File>()
        val pending = ArrayDeque(roots.filter { it.isDirectory })
        // The file names beside each folder still to walk, from its parent's listing: whether a romset
        // archive sits beside it is looked up here and not asked of the disk (on a share, four requests a folder).
        val siblings = HashMap<String, Set<String>>()
        while (pending.isNotEmpty()) {
            val directory = pending.removeFirst()
            val canonical = try {
                directory.canonicalPath
            } catch (e: Exception) {
                ScanLog.failed("folder path", directory, e)
                onUnreadable(directory)
                continue
            }
            if (!visited.add(canonical)) {
                continue
            }
            onDirectory(directory)
            val children = directory.listFiles()
            if (children == null) {
                ScanLog.unreadable(directory, "listFiles returned null")
                onUnreadable(directory)
                continue
            }
            if (FolderGames.isWiiUAddOn(children)) {
                continue
            }
            val folderGame = FolderGames.folderGame(children)
            if (folderGame != null) {
                result += folderGame
                continue
            }
            val visible = children.filter { it.isFile && !it.name.startsWith(".") }
            val pc98 = visible.filter(FolderGames::isPc98)
            result += FolderGames.pc98Games(directory, pc98)
            val files = (visible - pc98.toSet()).filter(RomClassifier::isCandidate)
            val referenced = referencedNames(files)
            val romsetDisc = isRomsetDiscFolder(directory, siblings.remove(directory.path))
            files.filterTo(result) { it.name.lowercase() !in referenced && !(romsetDisc && it.extension.equals("chd", ignoreCase = true)) }
            val names = children.filter { !it.isDirectory }.mapTo(HashSet()) { it.name.lowercase() }
            // An Xbox 360 SVOD package's <name>.data folder is the package's, not a folder of games
            val folders = children.filter {
                it.isDirectory && !it.name.startsWith(".") && !LocalMediaKind.isMediaFolder(it.name) && !Xbox360.isPackageData(it, names)
            }
            folders.forEach { siblings[it.path] = names }
            pending.addAll(folders)
        }
        return result
    }

    private fun isRomsetDiscFolder(directory: File, beside: Set<String>?): Boolean {
        if (beside != null) {
            return ROMSET_ARCHIVES.any { "${directory.name}.$it".lowercase() in beside }
        }
        // A root folder: its parent was not listed.
        val parent = directory.parentFile ?: return false
        return ROMSET_ARCHIVES.any { RomFiles.child(parent, "${directory.name}.$it").isFile }
    }

    private val ROMSET_ARCHIVES = listOf("zip", "7z", "ZIP", "7Z")

    private fun referencedNames(files: List<File>): Set<String> {
        val names = HashSet<String>()
        for (file in files) {
            when (file.extension.lowercase()) {
                "m3u" -> DiscProbe.discsOf(file).forEach { names += it.name.lowercase() }
                "cue" -> DiscProbe.cueTracks(file).forEach { names += it.substringAfterLast('/').substringAfterLast('\\').lowercase() }
                "toc" -> DiscProbe.tocTracks(file).forEach { names += it.substringAfterLast('/').substringAfterLast('\\').lowercase() }
            }
        }
        return names
    }
}
