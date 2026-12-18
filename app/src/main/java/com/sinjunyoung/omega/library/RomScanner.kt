package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.probe.DiscProbe
import java.io.File

object RomScanner {
    fun collect(roots: List<File>, excluded: List<File> = emptyList(), onDirectory: (File) -> Unit = {}): List<File> {
        val visited = excluded.mapNotNullTo(HashSet()) { runCatching { it.canonicalPath }.getOrNull() }
        val result = ArrayList<File>()
        val pending = ArrayDeque(roots.filter { it.isDirectory })
        while (pending.isNotEmpty()) {
            val directory = pending.removeFirst()
            val canonical = try {
                directory.canonicalPath
            } catch (e: Exception) {
                ScanLog.failed("folder path", directory, e)
                continue
            }
            if (!visited.add(canonical)) {
                continue
            }
            onDirectory(directory)
            val children = directory.listFiles()
            if (children == null) {
                ScanLog.unreadable(directory, "listFiles returned null")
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
            val romsetDisc = isRomsetDiscFolder(directory)
            files.filterTo(result) { it.name.lowercase() !in referenced && !(romsetDisc && it.extension.equals("chd", ignoreCase = true)) }
            children.filterTo(pending) { it.isDirectory && !it.name.startsWith(".") && !LocalMediaKind.isMediaFolder(it.name) }
        }
        return result
    }

    private fun isRomsetDiscFolder(directory: File): Boolean {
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
