package com.sinjunyoung.omega.scraper

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.ui.esde.EsdeSystemNames
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * A kind of scraped media: its folder (ES-DE's downloaded_media names, so a theme's image types map one to one and the
 * folder can be copied to or from ES-DE), and the ScreenScraper media types that fill it, the first found winning.
 */
enum class ScrapedMediaKind(val folder: String, val ssTypes: List<String>, val video: Boolean = false) {
    COVER("covers", listOf("box-2D")),
    BOX3D("3dboxes", listOf("box-3D")),
    SCREENSHOT("screenshots", listOf("ss")),
    TITLESCREEN("titlescreens", listOf("sstitle")),

    /** ES-DE's marquees are the games' logos: ScreenScraper's wheels. */
    MARQUEE("marquees", listOf("wheel", "wheel-hd", "wheel-steel", "wheel-carbon")),
    VIDEO("videos", listOf("video-normalized", "video"), video = true),
    ;

    /** Arcade games have flyers where other games have boxes. */
    fun ssTypesFor(system: GameSystem): List<String> = if (this == COVER && system == GameSystem.ARCADE) ssTypes + "flyer" else ssTypes

    companion object {
        /** ES-DE's image type names ("cover", "3dbox", "screenshot", "titlescreen", "marquee"). */
        fun ofImageType(type: String): ScrapedMediaKind? = when (type) {
            "cover" -> COVER
            "3dbox" -> BOX3D
            "screenshot" -> SCREENSHOT
            "titlescreen" -> TITLESCREEN
            "marquee" -> MARQUEE
            else -> null
        }
    }
}

/**
 * The scraped media: /Omega/media/<ES-DE system folder>/<kind folder>/<game file name>.<extension>. A folder is listed
 * once and kept until the scraper writes to it, so looking a game up costs no file access on the main thread after that.
 */
object ScrapedMedia {
    const val FOLDER = "media"

    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    private val VIDEO_EXTENSIONS = setOf("mp4")

    private val indexes = ConcurrentHashMap<String, Map<String, File>>()

    fun directory(userRoot: File, system: GameSystem, kind: ScrapedMediaKind): File =
        File(File(File(userRoot, FOLDER), EsdeSystemNames.folder(system)), kind.folder)

    fun stem(rom: RomEntry): String = rom.file.nameWithoutExtension

    fun find(userRoot: File, rom: RomEntry, kind: ScrapedMediaKind): File? {
        val directory = directory(userRoot, rom.system, kind)
        val index = indexes.getOrPut(directory.path) { read(directory, kind) }
        return index[stem(rom).lowercase()]
    }

    fun has(userRoot: File, rom: RomEntry, kind: ScrapedMediaKind): Boolean = find(userRoot, rom, kind) != null

    /** Where to write [rom]'s media of [kind] with [extension]; any other copy of it (another extension) is removed. */
    fun target(userRoot: File, rom: RomEntry, kind: ScrapedMediaKind, extension: String): File {
        val directory = directory(userRoot, rom.system, kind)
        directory.mkdirs()
        val stem = stem(rom)
        (IMAGE_EXTENSIONS + VIDEO_EXTENSIONS).filter { it != extension }.forEach { File(directory, "$stem.$it").delete() }
        return File(directory, "$stem.$extension")
    }

    /** The scraper wrote to [directory]: list it again at the next look-up. */
    fun changed(directory: File) {
        indexes.remove(directory.path)
    }

    fun clear() = indexes.clear()

    private fun read(directory: File, kind: ScrapedMediaKind): Map<String, File> {
        val extensions = if (kind.video) VIDEO_EXTENSIONS else IMAGE_EXTENSIONS
        val files = HashMap<String, File>()
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.extension.lowercase() in extensions && file.length() > 0) {
                files.putIfAbsent(file.nameWithoutExtension.lowercase(), file)
            }
        }
        return files
    }
}
