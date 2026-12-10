package com.sinjunyoung.omega.probe

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

data class EmbeddedInfo(val title: String?, val icon: ByteArray?)

object NdsBanner {
    private const val TITLE_OFFSET = 0x240
    private const val TITLE_SIZE = 0x100
    private const val JAPANESE = 0
    private const val ENGLISH = 1
    private const val KOREAN = 7

    fun read(source: ByteSource): EmbeddedInfo? {
        val header = source.read(0, 0x70)
        if (header.size < 0x70) {
            return null
        }
        val offset = header.u32le(0x68)
        if (offset == 0L || offset >= source.length) {
            return null
        }
        val banner = source.read(offset, 0xA40)
        if (banner.size < 0x840) {
            return null
        }
        val version = banner.u16le(0)
        val titles = (0 until 8).map { index ->
            val available = when {
                index < 6 -> true
                index == 6 -> version >= 2
                else -> version >= 3
            }
            if (available) titleAt(banner, index) else null
        }
        val title = listOf(titles[KOREAN], titles[JAPANESE], titles[ENGLISH]).firstOrNull { hasHangul(it) }
            ?: titles[ENGLISH]
            ?: titles[JAPANESE]
        return EmbeddedInfo(title, icon(banner))
    }

    private fun hasHangul(text: String?): Boolean = text != null && text.any { it in '가'..'힣' }

    private fun titleAt(banner: ByteArray, index: Int): String? {
        val start = TITLE_OFFSET + index * TITLE_SIZE
        if (banner.size < start + TITLE_SIZE) {
            return null
        }
        val raw = String(banner, start, TITLE_SIZE, Charsets.UTF_16LE).substringBefore('\u0000')
        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) {
            return null
        }
        val body = if (lines.size > 1) lines.dropLast(1) else lines
        return body.joinToString(" ")
    }

    private fun icon(banner: ByteArray): ByteArray {
        val palette = IntArray(16) { index ->
            if (index == 0) {
                0
            } else {
                val color = banner.u16le(0x220 + index * 2)
                val r = (color and 0x1F) * 255 / 31
                val g = ((color shr 5) and 0x1F) * 255 / 31
                val b = ((color shr 10) and 0x1F) * 255 / 31
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val pixels = IntArray(32 * 32)
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val tile = (y / 8) * 4 + x / 8
                val inTile = (y % 8) * 8 + x % 8
                val value = banner.u8(0x20 + tile * 32 + inTile / 2)
                val index = if (inTile % 2 == 0) value and 0x0F else value shr 4
                pixels[y * 32 + x] = palette[index]
            }
        }
        val bitmap = Bitmap.createBitmap(pixels, 32, 32, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }
}
