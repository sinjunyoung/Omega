package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import java.io.File

/**
 * An extracted Wii U title (code/, content/, meta/): the .rpx in code/ is what Cemu loads,
 * and meta/meta.xml beside it holds the title ID and the names, meta/iconTex.tga the icon.
 */
object WiiUMeta {
    data class Info(val titleId: String?, val productCode: String?, val title: String?, val iconFile: File?)

    /** meta.xml and iconTex.tga as read out of a .wua or a NUS title. */
    class Raw(val xml: String, val icon: ByteArray?)

    data class Parsed(val titleId: String?, val productCode: String?, val title: String?)

    fun parse(raw: Raw): Parsed = parse(raw.xml).let { (titleId, title) -> Parsed(titleId, productCode(element(raw.xml, "product_code")), title) }

    /**
     * The title type is the upper half of the title ID: 00050000 a game, 00050002 a demo; 0005000E is an update
     * and 0005000C DLC, which Cemu installs into a game and which are no game of their own.
     */
    fun isGameTitleId(titleId: String): Boolean {
        val type = titleId.uppercase().take(8)
        return type != "0005000E" && type != "0005000C"
    }

    /** The title ID in an extracted title's meta/meta.xml, read without the rest. */
    fun titleId(meta: File): String? = runCatching {
        meta.listFiles()?.firstOrNull { it.name.equals("meta.xml", ignoreCase = true) }?.let { parse(RomFiles.readText(it)).first }
    }.getOrNull()

    /** The four characters after WUP-P- (ALZP in WUP-P-ALZP), the game code GameTDB and the game DB use. */
    fun productCode(text: String?): String? =
        PRODUCT_CODE.find(text.orEmpty().uppercase())?.groupValues?.get(1)

    private val PRODUCT_CODE = Regex("WUP-[A-Z]-([A-Z0-9]{4})")

    private val LANGUAGES = listOf("ko", "ja", "en", "fr", "de", "it", "es", "zhs", "zht", "nl", "pt", "ru")

    fun metaFolder(rpx: File): File? {
        val code = rpx.parentFile ?: return null
        if (!code.name.equals("code", ignoreCase = true)) {
            return null
        }
        return code.parentFile?.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("meta", ignoreCase = true) }
    }

    fun read(rpx: File): Info? {
        val meta = metaFolder(rpx) ?: return null
        val xml = meta.listFiles()?.firstOrNull { it.name.equals("meta.xml", ignoreCase = true) }
        val icon = meta.listFiles()?.firstOrNull { it.name.equals("iconTex.tga", ignoreCase = true) }
        if (xml == null) {
            return Info(null, null, null, icon)
        }
        val text = RomFiles.readText(xml)
        val parsed = parse(text)
        return Info(parsed.first, productCode(element(text, "product_code")), parsed.second, icon)
    }

    /** Title ID (16 hex digits) and the best name: one in Hangul first, then English, then the rest. */
    fun parse(xml: String): Pair<String?, String?> {
        val titleId = element(xml, "title_id")?.uppercase()?.takeIf { it.length == 16 && it.all(Char::isLetterOrDigit) }
        val names = LANGUAGES.associateWith { language ->
            (element(xml, "longname_$language") ?: element(xml, "shortname_$language"))?.let(::clean)?.takeIf { it.isNotEmpty() }
        }
        val title = names.values.firstOrNull { name -> name != null && name.any { it in '가'..'힣' } }
            ?: names["en"]
            ?: names.values.firstOrNull { it != null }
        return titleId to title
    }

    private fun element(xml: String, name: String): String? {
        val match = Regex("<$name(?:\\s[^>]*)?>([\\s\\S]*?)</$name>").find(xml) ?: return null
        return match.groupValues[1]
    }

    private fun clean(value: String): String =
        value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
            .split('\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Uncompressed or RLE true-colour TGA (iconTex.tga is 128x128, 32 bits) as ARGB pixels, top row first. */
    fun decodeTga(data: ByteArray): Triple<Int, Int, IntArray>? {
        if (data.size < 18) {
            return null
        }
        val idLength = data.u8(0)
        val colorMapType = data.u8(1)
        val imageType = data.u8(2)
        val width = data.u16le(12)
        val height = data.u16le(14)
        val bits = data.u8(16)
        val descriptor = data.u8(17)
        if (colorMapType != 0 || (imageType != 2 && imageType != 10) || (bits != 24 && bits != 32) || width <= 0 || height <= 0 || width > 1024 || height > 1024) {
            return null
        }
        val bytesPerPixel = bits / 8
        val count = width * height
        val raw = IntArray(count)
        var offset = 18 + idLength
        var index = 0
        fun pixel(at: Int): Int {
            val b = data.u8(at)
            val g = data.u8(at + 1)
            val r = data.u8(at + 2)
            val a = if (bytesPerPixel == 4) data.u8(at + 3) else 0xFF
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        while (index < count) {
            if (imageType == 2) {
                if (offset + bytesPerPixel > data.size) return null
                raw[index++] = pixel(offset)
                offset += bytesPerPixel
            } else {
                if (offset >= data.size) return null
                val header = data.u8(offset++)
                val run = (header and 0x7F) + 1
                if (header and 0x80 != 0) {
                    if (offset + bytesPerPixel > data.size) return null
                    val value = pixel(offset)
                    offset += bytesPerPixel
                    repeat(run) { if (index < count) raw[index++] = value }
                } else {
                    repeat(run) {
                        if (offset + bytesPerPixel > data.size) return null
                        if (index < count) raw[index++] = pixel(offset)
                        offset += bytesPerPixel
                    }
                }
            }
        }
        val topFirst = descriptor and 0x20 != 0
        val rightFirst = descriptor and 0x10 != 0
        val pixels = IntArray(count)
        for (y in 0 until height) {
            val sourceY = if (topFirst) y else height - 1 - y
            for (x in 0 until width) {
                val sourceX = if (rightFirst) width - 1 - x else x
                pixels[y * width + x] = raw[sourceY * width + sourceX]
            }
        }
        return Triple(width, height, pixels)
    }

    private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF

    private fun ByteArray.u16le(at: Int): Int = u8(at) or (u8(at + 1) shl 8)
}
