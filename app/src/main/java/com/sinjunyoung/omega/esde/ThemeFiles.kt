package com.sinjunyoung.omega.esde

import org.w3c.dom.Element
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The files of one theme as its loads see them: each XML file parsed once and each path checked for existence once,
 * shared by the loads of all systems (most of a theme is the same includes and the same paths for every system, and a
 * file check is slow on Android's shared storage). ThemeLoader only reads the DOM, so sharing it is safe; each file is
 * parsed by one thread while others wait. A parse error isn't kept, so it's thrown again where it occurs.
 */
class ThemeFiles {
    private val parsed = ConcurrentHashMap<String, Lazy<Element>>()
    private val existing = ConcurrentHashMap<String, Boolean>()

    fun document(file: File): Element {
        val key = file.path
        val entry = parsed.getOrPut(key) { lazy(LazyThreadSafetyMode.SYNCHRONIZED) { XmlNodes.parseOrThrow(file) } }
        return try {
            entry.value
        } catch (e: ThemeException) {
            parsed.remove(key, entry)
            throw e
        }
    }

    fun isFile(path: String): Boolean = existing.getOrPut(path) { File(path).isFile }

    private val stamps = ConcurrentHashMap<String, Pair<Long, Long>>()

    /** [ThemeDataCache.stampOf], once per path: the systems' cached loads mostly depend on the same files. */
    fun stamp(path: String): Pair<Long, Long> = stamps.getOrPut(path) { ThemeDataCache.stampOf(File(path)) }
}
