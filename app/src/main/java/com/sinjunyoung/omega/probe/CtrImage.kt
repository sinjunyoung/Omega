package com.sinjunyoung.omega.probe

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream

data class CtrInfo(val code: String?, val title: String?, val icon: ByteArray?)

object CtrImage {
    private val productCode = Regex("^[A-Z]TR-[A-Z]-([A-Z0-9]{4})")
    private val bundleEntries = listOf(".3ds", ".app", ".cci", ".cxi", ".zcci", ".zcxi")
    private const val MEDIA_UNIT = 0x200L
    private const val ICON_SIZE = 48
    private const val SMDH_SIZE = 0x36C0
    private const val TITLE_ENTRY = 0x200
    private const val LARGE_ICON = 0x24C0
    private const val JAPANESE = 0
    private const val ENGLISH = 1
    private const val KOREAN = 10

    fun read(source: ByteSource): CtrInfo? {
        val image = unwrap(source) ?: return null
        val head = image.read(0, 0x200)
        if (head.ascii(0, 4) == "3DSX") {
            return homebrew(image, head)
        }
        val (ncch, header) = firstNcch(image, head) ?: return null
        val code = header.ascii(0x150, 16)?.let { productCode.find(it)?.groupValues?.get(1) }
        val encrypted = header.u8(0x18F) and 0x04 == 0
        val smdh = if (encrypted) null else exefsFile(image, ncch, header, "icon")
        return CtrInfo(code, smdh?.let(::title), smdh?.let(::icon))
    }

    fun titleId(source: ByteSource): String? {
        val image = unwrap(source) ?: return null
        val head = image.read(0, 0x200)
        val (_, header) = firstNcch(image, head) ?: return null
        return "%08x%08x".format(header.u32le(0x11C), header.u32le(0x118))
    }

    /** The first NCCH partition's offset and header: the image's own (a CXI) or a card image's (NCSD) first. */
    private fun firstNcch(image: ByteSource, head: ByteArray): Pair<Long, ByteArray>? {
        val ncch = when (head.ascii(0x100, 4)) {
            "NCSD" -> head.u32le(0x120) * MEDIA_UNIT
            "NCCH" -> 0L
            else -> return null
        }
        val header = image.read(ncch, 0x200)
        return if (header.ascii(0x100, 4) == "NCCH") ncch to header else null
    }

    private fun unwrap(source: ByteSource, depth: Int = 0): ByteSource? {
        if (depth > 3) {
            return null
        }
        val head = source.read(0, 0x200)
        if (head.size < 0x104) {
            return null
        }
        if (head.ascii(0x100, 4) == "NCSD" || head.ascii(0x100, 4) == "NCCH" || head.ascii(0, 4) == "3DSX") {
            return source
        }
        if (head.ascii(0, 4) == "Z3DS") {
            return unwrap(Z3dsSource(source), depth + 1)
        }
        if (head.ascii(0x101, 5) == "ustar") {
            return bundleEntry(source)?.let { unwrap(it, depth + 1) }
        }
        return null
    }

    private fun bundleEntry(source: ByteSource): ByteSource? {
        var offset = 0L
        while (offset + 512 <= source.length) {
            val block = source.read(offset, 512)
            if (block.size < 512 || block.all { it.toInt() == 0 }) {
                return null
            }
            val name = String(block, 0, 100, Charsets.UTF_8).substringBefore('\u0000')
            val size = block.ascii(124, 12)?.trim('\u0000', ' ')?.toLongOrNull(8) ?: return null
            val data = offset + 512
            if (bundleEntries.any { name.lowercase().endsWith(it) }) {
                return SubSource(source, data, size)
            }
            offset = data + (size + 511) / 512 * 512
        }
        return null
    }

    private fun exefsFile(image: ByteSource, ncch: Long, header: ByteArray, name: String): ByteArray? {
        val unit = MEDIA_UNIT shl header.u8(0x18E)
        val exefs = ncch + header.u32le(0x1A0) * unit
        if (header.u32le(0x1A4) == 0L) {
            return null
        }
        val table = image.read(exefs, 0x200)
        for (index in 0 until 10) {
            val entry = index * 16
            val entryName = table.ascii(entry, 8)?.substringBefore('\u0000') ?: continue
            if (entryName == name) {
                val size = table.u32le(entry + 12).toInt()
                return image.read(exefs + 0x200 + table.u32le(entry + 8), size).takeIf { size > 0 }
            }
        }
        return null
    }

    private fun homebrew(image: ByteSource, head: ByteArray): CtrInfo? {
        if (head.u16le(4) <= 0x20) {
            return CtrInfo(null, null, null)
        }
        val offset = head.u32le(0x20)
        val size = head.u32le(0x24).toInt()
        if (size < SMDH_SIZE) {
            return CtrInfo(null, null, null)
        }
        val smdh = image.read(offset, size)
        return CtrInfo(null, title(smdh), icon(smdh))
    }

    private fun title(smdh: ByteArray): String? {
        if (smdh.ascii(0, 4) != "SMDH" || smdh.size < SMDH_SIZE) {
            return null
        }
        val titles = (0 until 16).map { index ->
            val start = 0x8 + index * TITLE_ENTRY
            val long = String(smdh, start + 0x80, 0x100, Charsets.UTF_16LE).substringBefore('\u0000')
            val short = String(smdh, start, 0x80, Charsets.UTF_16LE).substringBefore('\u0000')
            (long.ifBlank { short }).replace('\n', ' ').trim().takeIf { it.isNotEmpty() }
        }
        return listOf(titles[KOREAN], titles[JAPANESE], titles[ENGLISH]).firstOrNull { it != null && it.any { c -> c in '가'..'힣' } }
            ?: titles[ENGLISH]
            ?: titles[JAPANESE]
            ?: titles.firstOrNull { it != null }
    }

    private fun icon(smdh: ByteArray): ByteArray? {
        if (smdh.ascii(0, 4) != "SMDH" || smdh.size < SMDH_SIZE) {
            return null
        }
        val pixels = IntArray(ICON_SIZE * ICON_SIZE)
        val tilesPerRow = ICON_SIZE / 8
        for (index in 0 until ICON_SIZE * ICON_SIZE) {
            val tile = index / 64
            val within = index % 64
            val x = (tile % tilesPerRow) * 8 + ((within and 1) or ((within shr 1) and 2) or ((within shr 2) and 4))
            val y = (tile / tilesPerRow) * 8 + (((within shr 1) and 1) or ((within shr 2) and 2) or ((within shr 3) and 4))
            val color = smdh.u16le(LARGE_ICON + index * 2)
            val r = (color shr 11 and 0x1F) * 255 / 31
            val g = (color shr 5 and 0x3F) * 255 / 63
            val b = (color and 0x1F) * 255 / 31
            pixels[y * ICON_SIZE + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val bitmap = Bitmap.createBitmap(pixels, ICON_SIZE, ICON_SIZE, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }
}

class SubSource(private val parent: ByteSource, private val start: Long, size: Long) : ByteSource {
    override val length: Long = size

    override fun read(offset: Long, size: Int): ByteArray {
        if (offset >= length || size <= 0) {
            return ByteArray(0)
        }
        return parent.read(start + offset, minOf(size.toLong(), length - offset).toInt())
    }

    override fun close() = Unit
}

class Z3dsSource(private val parent: ByteSource) : ByteSource {
    private val base: Long
    private val frames: List<Frame>
    private var cachedIndex = -1
    private var cached = ByteArray(0)

    override val length: Long

    private class Frame(val compressedOffset: Long, val compressedSize: Int, val offset: Long, val size: Int)

    init {
        val header = parent.read(0, 0x20)
        base = header.u16le(0xA) + header.u32le(0xC)
        val compressedSize = header.u32le(0x10) or (header.u32le(0x14) shl 32)
        val end = if (compressedSize > 0 && base + compressedSize <= parent.length) base + compressedSize else parent.length
        val footer = parent.read(end - 9, 9)
        if (footer.size < 9 || footer.u32le(5) != SEEKABLE_MAGIC) {
            throw java.io.IOException("Missing seek table")
        }
        val count = footer.u32le(0).toInt()
        val entrySize = if (footer.u8(4) and 0x80 != 0) 12 else 8
        val table = parent.read(end - 9 - count.toLong() * entrySize, count * entrySize)
        var compressed = base
        var decompressed = 0L
        frames = (0 until count).map { index ->
            val compressedSize = table.u32le(index * entrySize).toInt()
            val size = table.u32le(index * entrySize + 4).toInt()
            Frame(compressed, compressedSize, decompressed, size).also {
                compressed += compressedSize
                decompressed += size
            }
        }
        length = decompressed
    }

    override fun read(offset: Long, size: Int): ByteArray {
        if (offset >= length || size <= 0) {
            return ByteArray(0)
        }
        val total = minOf(size.toLong(), length - offset).toInt()
        val result = ByteArray(total)
        var written = 0
        while (written < total) {
            val position = offset + written
            val index = frameAt(position)
            val data = frame(index) ?: return result.copyOf(written)
            val inFrame = (position - frames[index].offset).toInt()
            val count = minOf(total - written, data.size - inFrame)
            if (count <= 0) {
                return result.copyOf(written)
            }
            System.arraycopy(data, inFrame, result, written, count)
            written += count
        }
        return result
    }

    private fun frameAt(position: Long): Int {
        var low = 0
        var high = frames.size - 1
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (frames[middle].offset <= position) low = middle else high = middle - 1
        }
        return low
    }

    private fun frame(index: Int): ByteArray? {
        if (index == cachedIndex) {
            return cached
        }
        val frame = frames[index]
        val compressed = parent.read(frame.compressedOffset, frame.compressedSize)
        val data = ZstdNative.decompress(compressed, frame.size) ?: return null
        cachedIndex = index
        cached = data
        return data
    }

    override fun close() = Unit

    private companion object {
        const val SEEKABLE_MAGIC = 0x8F92EAB1L
    }
}

object ZstdNative {
    init {
        System.loadLibrary("omega_libretro")
    }

    external fun decompress(source: ByteArray, size: Int): ByteArray?
}
