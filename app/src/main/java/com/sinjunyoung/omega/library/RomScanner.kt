package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.probe.DiscProbe
import java.io.File

object RomScanner {
    fun collect(roots: List<File>, onDirectory: (File) -> Unit = {}): List<File> {
        val visited = HashSet<String>()
        val result = ArrayList<File>()
        val pending = ArrayDeque(roots.filter { it.isDirectory })
        while (pending.isNotEmpty()) {
            val directory = pending.removeFirst()
            val canonical = try {
                directory.canonicalPath
            } catch (e: Exception) {
                continue
            }
            if (!visited.add(canonical)) {
                continue
            }
            onDirectory(directory)
            val children = directory.listFiles() ?: continue
            val files = children.filter { it.isFile && !it.name.startsWith(".") && RomClassifier.isCandidate(it) }
            val referenced = referencedNames(files)
            files.filterTo(result) { it.name.lowercase() !in referenced }
            children.filterTo(pending) { it.isDirectory && !it.name.startsWith(".") }
        }
        return result
    }

    private fun referencedNames(files: List<File>): Set<String> {
        val names = HashSet<String>()
        for (file in files) {
            when (file.extension.lowercase()) {
                "m3u" -> DiscProbe.discsOf(file).forEach { names += it.name.lowercase() }
                "cue" -> DiscProbe.cueTracks(file).forEach { names += it.substringAfterLast('/').substringAfterLast('\\').lowercase() }
            }
        }
        return names
    }
}
