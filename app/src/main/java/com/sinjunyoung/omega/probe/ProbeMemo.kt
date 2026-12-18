package com.sinjunyoung.omega.probe

import java.io.File

/**
 * The last disc probes, by path, size and time: a scan probes a disc to classify it and again to
 * identify it, and on a network share each probe is a few round trips per sector read.
 */
internal class ProbeMemo(private val limit: Int = 256) {
    private class Probed(val stamp: String, val info: DiscInfo?)

    private val probed = object : LinkedHashMap<String, Probed>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Probed>): Boolean = size > limit
    }

    fun get(file: File, probe: () -> DiscInfo?): DiscInfo? {
        val stamp = "${file.length()}:${file.lastModified()}"
        synchronized(probed) {
            probed[file.path]?.takeIf { it.stamp == stamp }?.let { return it.info }
        }
        val info = probe()
        synchronized(probed) {
            probed[file.path] = Probed(stamp, info)
        }
        return info
    }
}
