package com.sinjunyoung.omega.probe

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

/**
 * An Xbox game's title image: the $$XTIMAGE section of its default.xbe, an XPR0 packed resource holding one texture
 * (the dashboard's 128x128 DXT1). The XBE is not encrypted, so the section is read where its header puts it.
 *
 * XBE header: base address 0x104, header size 0x108, section count 0x11C, section headers address 0x120; a section
 * header (0x38 bytes) has the raw address and size at 0x0C and 0x10 and its name's address at 0x14. XPR0: magic, size,
 * header size, then the texture: common (type 4 in bits 16-18), data offset after the header, lock, format (D3D format
 * in bits 8-15, log2 width and height in bits 20-23 and 24-27) and size (width - 1 and height - 1 in 12-bit fields when
 * the texture is not a power of two).
 */
object XbeImage {
    class Pixels(val width: Int, val height: Int, val argb: IntArray)

    /** Reads [size] bytes of the XBE at [offset] from its start; fewer at its end. */
    fun interface Reader {
        fun read(offset: Long, size: Int): ByteArray?
    }

    private const val SECTION = "\$\$XTIMAGE"
    private const val BASE = 0x104
    private const val HEADER_SIZE = 0x108
    private const val SECTION_COUNT = 0x11C
    private const val SECTION_HEADERS = 0x120
    private const val SECTION_HEADER = 0x38
    private const val MAX_HEADER = 0x10000
    private const val MAX_SECTIONS = 256
    private const val MAX_IMAGE = 0x40000
    private const val MAX_SIDE = 512
    private const val TEXTURE = 4
    private const val DXT1 = 0x0C
    private const val DXT3 = 0x0E
    private const val DXT5 = 0x0F

    fun read(reader: Reader): Pixels? = runCatching { readOrNull(reader) }.getOrNull()

    fun png(pixels: Pixels): ByteArray {
        val bitmap = Bitmap.createBitmap(pixels.argb, pixels.width, pixels.height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private fun readOrNull(reader: Reader): Pixels? {
        val start = reader.read(0, SECTION_HEADERS + 4) ?: return null
        if (start.size < SECTION_HEADERS + 4 || start.ascii(0, 4) != "XBEH") {
            return null
        }
        val base = start.u32le(BASE)
        val headerSize = start.u32le(HEADER_SIZE).takeIf { it in (SECTION_HEADERS + 4).toLong()..MAX_HEADER.toLong() } ?: return null
        val header = reader.read(0, headerSize.toInt())?.takeIf { it.size.toLong() == headerSize } ?: return null
        val count = header.u32le(SECTION_COUNT).coerceAtMost(MAX_SECTIONS.toLong()).toInt()
        val sections = (header.u32le(SECTION_HEADERS) - base).takeIf { it >= 0 }?.toInt() ?: return null
        for (index in 0 until count) {
            val at = sections + index * SECTION_HEADER
            if (at + SECTION_HEADER > header.size) {
                return null
            }
            val name = (header.u32le(at + 0x14) - base).takeIf { it in 0 until header.size }?.toInt() ?: continue
            val end = (name until minOf(header.size, name + 32)).firstOrNull { header[it] == 0.toByte() } ?: continue
            if (String(header, name, end - name, Charsets.ISO_8859_1) != SECTION) {
                continue
            }
            val size = header.u32le(at + 0x10).takeIf { it in 1..MAX_IMAGE.toLong() } ?: return null
            val data = reader.read(header.u32le(at + 0x0C), size.toInt())?.takeIf { it.size.toLong() == size } ?: return null
            return texture(data)
        }
        return null
    }

    /** The first texture of an XPR0, decoded. */
    fun texture(xpr: ByteArray): Pixels? {
        if (xpr.size < 32 || xpr.ascii(0, 4) != "XPR0") {
            return null
        }
        val headerSize = xpr.u32le(8)
        val common = xpr.u32le(12)
        if (((common shr 16) and 7) != TEXTURE.toLong()) {
            return null
        }
        val offset = headerSize + xpr.u32le(16)
        val format = xpr.u32le(24)
        val size = xpr.u32le(28)
        val width: Int
        val height: Int
        if (size != 0L) {
            width = ((size and 0xFFF) + 1).toInt()
            height = (((size shr 12) and 0xFFF) + 1).toInt()
        } else {
            width = 1 shl ((format shr 20) and 0xF).toInt()
            height = 1 shl ((format shr 24) and 0xF).toInt()
        }
        if (width !in 4..MAX_SIDE || height !in 4..MAX_SIDE || offset < 0 || offset >= xpr.size) {
            return null
        }
        val kind = ((format shr 8) and 0xFF).toInt()
        val blockSize = when (kind) {
            DXT1 -> 8
            DXT3, DXT5 -> 16
            else -> return null
        }
        if (offset + (width / 4) * (height / 4) * blockSize > xpr.size) {
            return null
        }
        return Pixels(width, height, dxt(xpr, offset.toInt(), width, height, kind))
    }

    private fun dxt(data: ByteArray, start: Int, width: Int, height: Int, kind: Int): IntArray {
        val pixels = IntArray(width * height)
        val colors = IntArray(4)
        val alphas = IntArray(16)
        var at = start
        for (blockY in 0 until height / 4) {
            for (blockX in 0 until width / 4) {
                if (kind == DXT3) {
                    for (index in 0 until 16) {
                        alphas[index] = ((data.u8(at + index / 2) shr ((index % 2) * 4)) and 0xF) * 17
                    }
                    at += 8
                } else if (kind == DXT5) {
                    dxt5Alpha(data, at, alphas)
                    at += 8
                }
                val c0 = data.u16le(at)
                val c1 = data.u16le(at + 2)
                colors[0] = rgb565(c0)
                colors[1] = rgb565(c1)
                if (c0 > c1 || kind != DXT1) {
                    colors[2] = mix(colors[0], colors[1], 2, 1, 3)
                    colors[3] = mix(colors[0], colors[1], 1, 2, 3)
                } else {
                    colors[2] = mix(colors[0], colors[1], 1, 1, 2)
                    colors[3] = 0
                }
                val indices = data.u32le(at + 4)
                for (index in 0 until 16) {
                    val code = ((indices shr (index * 2)) and 3).toInt()
                    var color = colors[code]
                    if (kind != DXT1) {
                        color = (color and 0xFFFFFF) or (alphas[index] shl 24)
                    }
                    pixels[(blockY * 4 + index / 4) * width + blockX * 4 + index % 4] = color
                }
                at += 8
            }
        }
        return pixels
    }

    private fun dxt5Alpha(data: ByteArray, at: Int, alphas: IntArray) {
        val a0 = data.u8(at)
        val a1 = data.u8(at + 1)
        val table = IntArray(8)
        table[0] = a0
        table[1] = a1
        if (a0 > a1) {
            for (step in 1..6) table[step + 1] = ((7 - step) * a0 + step * a1) / 7
        } else {
            for (step in 1..4) table[step + 1] = ((5 - step) * a0 + step * a1) / 5
            table[6] = 0
            table[7] = 255
        }
        var bits = 0L
        for (index in 0 until 6) bits = bits or (data.u8(at + 2 + index).toLong() shl (index * 8))
        for (index in 0 until 16) alphas[index] = table[((bits shr (index * 3)) and 7).toInt()]
    }

    private fun rgb565(value: Int): Int {
        val r = (value shr 11) and 0x1F
        val g = (value shr 5) and 0x3F
        val b = value and 0x1F
        return (0xFF shl 24) or (((r shl 3) or (r shr 2)) shl 16) or (((g shl 2) or (g shr 4)) shl 8) or ((b shl 3) or (b shr 2))
    }

    private fun mix(first: Int, second: Int, a: Int, b: Int, total: Int): Int {
        var result = 0xFF shl 24
        for (shift in intArrayOf(16, 8, 0)) {
            val value = (((first shr shift) and 0xFF) * a + ((second shr shift) and 0xFF) * b) / total
            result = result or (value shl shift)
        }
        return result
    }
}
