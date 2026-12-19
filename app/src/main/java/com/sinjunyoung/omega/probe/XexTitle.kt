package com.sinjunyoung.omega.probe

import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * An Xbox 360 executable's own title and icon, from the title's XDBF resource (named after its title ID) inside the
 * executable image, as Xenia reads them (xenia-edge src/xenia/cpu/xex_module.cc, kernel/xam/xdbf/xdbf_io.h and
 * spa_info.cc). The image is AES-128-CBC encrypted with a session key, which is the header's aes_key decrypted with the
 * retail key; CBC runs on through the whole image, so the resource is decrypted from the cipher block before it, and
 * only its bytes are read. Images with basic compression (data blocks, each followed by zeros) and uncompressed ones
 * are read; LZX-compressed ones (normal compression) would have to be inflated from the start, so they give nothing.
 */
object XexTitle {
    data class Title(val name: String?, val icon: ByteArray?)

    /** Reads [size] bytes of the executable at [offset] from its start; fewer at its end. */
    fun interface Reader {
        fun read(offset: Long, size: Int): ByteArray?
    }

    private val RETAIL_KEY = byteArrayOf(
        0x20, 0xB1.toByte(), 0x85.toByte(), 0xA5.toByte(), 0x9D.toByte(), 0x28, 0xFD.toByte(), 0xC3.toByte(),
        0x40, 0x58, 0x3F, 0xBB.toByte(), 0x08, 0x96.toByte(), 0xBF.toByte(), 0x91.toByte(),
    )
    private const val XEX_MAGIC = "XEX2"
    private const val HEADER_SIZE = 0x08
    private const val SECURITY_OFFSET = 0x10
    private const val HEADER_COUNT = 0x14
    private const val HEADERS = 0x18
    private const val MAX_HEADER = 0x100000
    private const val MAX_HEADERS = 64
    private const val RESOURCE_INFO_KEY = 0x000002FFL
    private const val FILE_FORMAT_KEY = 0x000003FFL
    private const val LOAD_ADDRESS = 0x110
    private const val AES_KEY = 0x150
    private const val ENCRYPTION_NONE = 0
    private const val ENCRYPTION_NORMAL = 1
    private const val COMPRESSION_NONE = 0
    private const val COMPRESSION_BASIC = 1
    private const val MAX_RESOURCE = 4 * 1024 * 1024
    private const val AES_BLOCK = 16

    private const val XDBF_MAGIC = "XDBF"
    private const val XDBF_HEADER = 24
    private const val XDBF_ENTRY = 18
    private const val XDBF_FREE_ENTRY = 8
    private const val SECTION_METADATA = 1
    private const val SECTION_IMAGE = 2
    private const val SECTION_STRINGS = 3
    private const val ID_TITLE = 0x8000L
    private const val ID_XSTC = 0x58535443L
    private const val LANGUAGE_ENGLISH = 1L
    private const val LANGUAGE_KOREAN = 7L
    private const val STRING_TABLE_HEADER = 14

    fun read(reader: Reader): Title? = runCatching { readOrNull(reader) }.getOrNull()

    private fun readOrNull(reader: Reader): Title? {
        val start = reader.read(0, HEADERS) ?: return null
        if (start.size < HEADERS || start.ascii(0, 4) != XEX_MAGIC) {
            return null
        }
        val headerSize = start.u32be(HEADER_SIZE)
        if (headerSize !in HEADERS.toLong()..MAX_HEADER.toLong()) {
            return null
        }
        val header = reader.read(0, headerSize.toInt())?.takeIf { it.size.toLong() == headerSize } ?: return null
        var resource: LongArray? = null
        var format = -1
        val count = header.u32be(HEADER_COUNT).coerceAtMost(MAX_HEADERS.toLong()).toInt()
        for (index in 0 until count) {
            val entry = HEADERS + index * 8
            if (entry + 8 > header.size) {
                return null
            }
            val value = header.u32be(entry + 4).toInt()
            when (header.u32be(entry)) {
                // The first resource is the title's XDBF, named after its title ID
                RESOURCE_INFO_KEY -> if (value >= 0 && value + 4 + 16 <= header.size) {
                    resource = longArrayOf(header.u32be(value + 4 + 8), header.u32be(value + 4 + 12))
                }
                FILE_FORMAT_KEY -> if (value >= 0 && value + 8 <= header.size) format = value
            }
        }
        val (address, size) = resource?.let { it[0] to it[1] } ?: return null
        if (format < 0 || size !in 1..MAX_RESOURCE.toLong()) {
            return null
        }
        val security = header.u32be(SECURITY_OFFSET).toInt()
        if (security < 0 || security + AES_KEY + AES_BLOCK > header.size) {
            return null
        }
        val offset = address - header.u32be(security + LOAD_ADDRESS)
        if (offset < 0) {
            return null
        }
        val encryption = header.u16be(format + 4)
        val key = when (encryption) {
            ENCRYPTION_NORMAL -> decryptBlock(header.copyOfRange(security + AES_KEY, security + AES_KEY + AES_BLOCK))
            ENCRYPTION_NONE -> null
            else -> return null
        }
        val segments = when (header.u16be(format + 6)) {
            COMPRESSION_NONE -> listOf(Segment(0, Long.MAX_VALUE, 0))
            COMPRESSION_BASIC -> basicSegments(header, format) ?: return null
            else -> return null
        }
        val data = imageBytes(reader, headerSize, segments, key, offset, size.toInt()) ?: return null
        return xdbf(data)
    }

    /** A run of the image held in the file: [length] bytes at image offset [image], cipher stream offset [stream]. */
    private class Segment(val image: Long, val length: Long, val stream: Long)

    private fun basicSegments(header: ByteArray, format: Int): List<Segment>? {
        val infoSize = header.u32be(format)
        if (infoSize < 8 || format + infoSize > header.size) {
            return null
        }
        val segments = ArrayList<Segment>()
        var image = 0L
        var stream = 0L
        for (index in 0 until ((infoSize - 8) / 8).toInt()) {
            val block = format + 8 + index * 8
            val dataSize = header.u32be(block)
            val zeroSize = header.u32be(block + 4)
            segments += Segment(image, dataSize, stream)
            image += dataSize + zeroSize
            stream += dataSize
        }
        return segments
    }

    /** [size] bytes of the image at [offset]: decrypted from the file where a segment holds them, zeros between. */
    private fun imageBytes(reader: Reader, headerSize: Long, segments: List<Segment>, key: ByteArray?, offset: Long, size: Int): ByteArray? {
        val result = ByteArray(size)
        for (segment in segments) {
            val from = maxOf(offset, segment.image)
            val to = minOf(offset + size, segment.image + segment.length)
            if (from >= to) {
                continue
            }
            val streamFrom = segment.stream + (from - segment.image)
            val bytes = streamBytes(reader, headerSize, key, streamFrom, (to - from).toInt()) ?: return null
            bytes.copyInto(result, (from - offset).toInt())
        }
        return result
    }

    /** [size] bytes of the image data at [position] of the cipher stream, decrypted from the block before them on. */
    private fun streamBytes(reader: Reader, headerSize: Long, key: ByteArray?, position: Long, size: Int): ByteArray? {
        if (key == null) {
            return reader.read(headerSize + position, size)?.takeIf { it.size == size }
        }
        val aligned = position - position % AES_BLOCK
        val skip = (position - aligned).toInt()
        val length = (skip + size + AES_BLOCK - 1) / AES_BLOCK * AES_BLOCK
        val iv = if (aligned == 0L) ByteArray(AES_BLOCK) else reader.read(headerSize + aligned - AES_BLOCK, AES_BLOCK) ?: return null
        val cipherText = reader.read(headerSize + aligned, length) ?: return null
        if (iv.size != AES_BLOCK || cipherText.size < skip + size) {
            return null
        }
        val whole = cipherText.copyOf(cipherText.size - cipherText.size % AES_BLOCK)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val plain = cipher.doFinal(whole)
        return if (plain.size < skip + size) null else plain.copyOfRange(skip, skip + size)
    }

    private fun decryptBlock(block: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(RETAIL_KEY, "AES"))
        return cipher.doFinal(block)
    }

    /** The title name (Korean, else the title's default language, else English) and icon of an XDBF. */
    fun xdbf(data: ByteArray): Title? {
        if (data.size < XDBF_HEADER || data.ascii(0, 4) != XDBF_MAGIC) {
            return null
        }
        val entryCount = data.u32be(8)
        val entryUsed = data.u32be(12)
        val freeCount = data.u32be(16)
        val dataStart = XDBF_HEADER + entryCount * XDBF_ENTRY + freeCount * XDBF_FREE_ENTRY
        if (entryUsed > entryCount || dataStart > data.size) {
            return null
        }
        fun entry(section: Int, id: Long): ByteArray? {
            for (index in 0 until entryUsed.toInt()) {
                val at = XDBF_HEADER + index * XDBF_ENTRY
                if (data.u16be(at) != section || data.u64be(at + 2) != id) {
                    continue
                }
                val from = dataStart + data.u32be(at + 10)
                val to = from + data.u32be(at + 14)
                return if (to <= data.size) data.copyOfRange(from.toInt(), to.toInt()) else null
            }
            return null
        }
        val defaultLanguage = entry(SECTION_METADATA, ID_XSTC)?.takeIf { it.size >= 16 }?.u32be(12) ?: LANGUAGE_ENGLISH
        val name = listOf(LANGUAGE_KOREAN, defaultLanguage, LANGUAGE_ENGLISH).distinct()
            .firstNotNullOfOrNull { language -> entry(SECTION_STRINGS, language)?.let { titleString(it) } }
        val icon = entry(SECTION_IMAGE, ID_TITLE)?.takeIf { it.size > 8 && it.ascii(1, 3) == "PNG" }
        return if (name == null && icon == null) null else Title(name, icon)
    }

    private fun titleString(table: ByteArray): String? {
        if (table.size < STRING_TABLE_HEADER || table.ascii(0, 4) != "XSTR") {
            return null
        }
        var at = STRING_TABLE_HEADER
        repeat(table.u16be(12)) {
            if (at + 4 > table.size) {
                return null
            }
            val id = table.u16be(at).toLong()
            val length = table.u16be(at + 2)
            if (at + 4 + length > table.size) {
                return null
            }
            if (id == ID_TITLE) {
                return String(table, at + 4, length, Charsets.UTF_8).trim().ifEmpty { null }
            }
            at += 4 + length
        }
        return null
    }
}
