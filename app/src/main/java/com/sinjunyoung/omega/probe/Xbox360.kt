package com.sinjunyoung.omega.probe

import java.io.File

/**
 * Xbox 360 games as Xenia opens them, read as Xenia reads them (xenia-edge src/xenia/kernel/util/xex2_info.h and
 * src/xenia/vfs/devices/stfs_xbox.h): an executable's title ID from its XEX2 execution info, and a package's
 * (Games on Demand, Xbox Live Arcade, demo, indie game: one file with no extension, an SVOD package with its
 * <name>.data folder beside it) content type, title ID, title name and thumbnail from its XContent header.
 */
object Xbox360 {
    const val DEFAULT_XEX = "default.xex"

    private const val XEX_MAGIC = "XEX2"
    private const val XEX_HEADERS = 0x18
    private const val XEX_HEADER_ENTRY = 8
    private const val EXECUTION_INFO_KEY = 0x00040006L
    private const val EXECUTION_TITLE_ID = 0x0C
    private const val EXECUTION_INFO_SIZE = 0x18
    private const val MAX_XEX_HEADERS = 64
    const val XEX_PROBE_BYTES = 0x10000

    private val PACKAGE_MAGICS = setOf("LIVE", "CON ", "PIRS")
    private const val CONTENT_TYPE = 0x344
    private const val PACKAGE_TITLE_ID = 0x360
    private const val DISPLAY_NAME = 0x411
    private const val TITLE_NAME = 0x1691
    private const val NAME_BYTES = 0x80
    private const val THUMBNAIL_SIZE = 0x1712
    private const val THUMBNAIL = 0x171A
    private const val MAX_THUMBNAIL = 0x4000
    private const val PACKAGE_HEADER_BYTES = THUMBNAIL

    /** Games on Demand (kXbox360Title), Xbox Live Arcade (kArcadeTitle), demos and indie games: not updates, DLC or original Xbox games. */
    private val GAME_CONTENT = setOf(0x00007000L, 0x000D0000L, 0x00080000L, 0x02000000L)
    private val CONTENT_FOLDERS = GAME_CONTENT.map { it.toString(16).uppercase().padStart(8, '0') }.toSet()
    private val HEX = Regex("[0-9A-Fa-f]+")

    data class Package(val titleId: String, val title: String?, val thumbnail: ByteArray?)

    /** An executable's title ID, as eight hex digits, from the start of its file ([XEX_PROBE_BYTES] are enough). */
    fun xexTitleId(header: ByteArray): String? {
        if (header.ascii(0, 4) != XEX_MAGIC || header.size < XEX_HEADERS) {
            return null
        }
        val count = header.u32be(0x14).coerceAtMost(MAX_XEX_HEADERS.toLong()).toInt()
        for (index in 0 until count) {
            val entry = XEX_HEADERS + index * XEX_HEADER_ENTRY
            if (entry + XEX_HEADER_ENTRY > header.size) {
                return null
            }
            if (header.u32be(entry) != EXECUTION_INFO_KEY) {
                continue
            }
            val offset = header.u32be(entry + 4)
            if (offset < 0 || offset + EXECUTION_INFO_SIZE > header.size) {
                return null
            }
            return titleIdText(header.u32be(offset.toInt() + EXECUTION_TITLE_ID))
        }
        return null
    }

    fun xexTitleId(file: File): String? = runCatching { FileSource(file).use { xexTitleId(it.read(0, XEX_PROBE_BYTES)) } }.getOrNull()

    /** An executable's own title and icon (see [XexTitle]). */
    fun xexTitle(file: File): XexTitle.Title? = runCatching { FileSource(file).use { source -> XexTitle.read { offset, size -> source.read(offset, size) } } }.getOrNull()

    /** A file in a game's extracted folder: its default.xex. */
    fun isDefaultXex(file: File): Boolean = file.name.equals(DEFAULT_XEX, ignoreCase = true)

    /**
     * A package by its path alone (no file access): no extension, and either a content ID's 40 hex digits as its
     * name or a game content type's folder (00007000, 000D0000...) as its parent, as Xbox 360 content is kept.
     */
    fun isPackagePath(file: File): Boolean {
        if (file.name.contains('.')) {
            return false
        }
        if (file.name.length == 40 && HEX.matches(file.name)) {
            return true
        }
        return file.parentFile?.name?.uppercase() in CONTENT_FOLDERS
    }

    /** An SVOD package's data folder (<name>.data beside the package <name>): not walked by the scanner. */
    fun isPackageData(folder: File, besideNames: Set<String>): Boolean {
        val name = folder.name
        return name.endsWith(".data", ignoreCase = true) && name.dropLast(5).lowercase() in besideNames
    }

    fun readPackage(source: ByteSource): Package? {
        if (source.length < PACKAGE_HEADER_BYTES) {
            return null
        }
        val header = source.read(0, PACKAGE_HEADER_BYTES)
        if (header.size < PACKAGE_HEADER_BYTES || header.ascii(0, 4) !in PACKAGE_MAGICS || header.u32be(CONTENT_TYPE) !in GAME_CONTENT) {
            return null
        }
        val title = utf16be(header, TITLE_NAME) ?: utf16be(header, DISPLAY_NAME)
        val thumbnailSize = header.u32be(THUMBNAIL_SIZE)
        val thumbnail = if (thumbnailSize in 1..MAX_THUMBNAIL.toLong()) source.read(THUMBNAIL.toLong(), thumbnailSize.toInt()).takeIf { isPng(it) } else null
        return Package(titleIdText(header.u32be(PACKAGE_TITLE_ID)), title, thumbnail)
    }

    fun readPackage(file: File): Package? = runCatching { FileSource(file).use(::readPackage) }.getOrNull()

    fun isPackage(file: File): Boolean = isPackagePath(file) && readPackage(file) != null

    private fun titleIdText(id: Long): String = id.toString(16).uppercase().padStart(8, '0')

    private fun utf16be(data: ByteArray, offset: Int): String? =
        String(data, offset, NAME_BYTES, Charsets.UTF_16BE).substringBefore('\u0000').trim().ifEmpty { null }

    private fun isPng(data: ByteArray): Boolean = data.size > 8 && data.ascii(1, 3) == "PNG"
}
