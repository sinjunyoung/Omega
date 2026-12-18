package com.sinjunyoung.omega.library

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

object ZipNames {
    private const val EOCD = 0x06054b50
    private const val ZIP64_LOCATOR = 0x07064b50
    private const val ZIP64_EOCD = 0x06064b50
    private const val CENTRAL = 0x02014b50
    private const val ZIP64_EXTRA = 0x0001
    private const val EOCD_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val STORED = 0
    private const val DEFLATED = 8
    private const val LOCAL = 0x04034b50
    private const val LOCAL_SIZE = 30

    private class Entry(val name: String, val method: Int, val compressedSize: Long, val size: Long, val offset: Long)

    fun read(file: File): List<String> = entries(file).map { it.name }

    /** Bytes of the first entry whose raw (ISO-8859-1) name matches, or null; read here and not through ZipFile, which refuses zips with duplicate names. */
    fun readEntry(file: File, limit: Int, matches: (String) -> Boolean): ByteArray? {
        val entry = entries(file).firstOrNull { !it.name.endsWith('/') && matches(it.name) } ?: return null
        if (entry.size > limit || entry.compressedSize > Int.MAX_VALUE || (entry.method != STORED && entry.method != DEFLATED)) {
            return null
        }
        return RandomAccessFile(file, "r").use { handle ->
            val header = ByteArray(LOCAL_SIZE)
            handle.seek(entry.offset)
            handle.readFully(header)
            val local = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            if (local.getInt(0) != LOCAL) {
                throw IOException("bad local header: ${file.path}")
            }
            val nameLength = local.getShort(26).toInt() and 0xFFFF
            val extraLength = local.getShort(28).toInt() and 0xFFFF
            val data = ByteArray(entry.compressedSize.toInt())
            handle.seek(entry.offset + LOCAL_SIZE + nameLength + extraLength)
            handle.readFully(data)
            if (entry.method == STORED) {
                data
            } else {
                val inflater = Inflater(true)
                try {
                    inflater.setInput(data)
                    val out = ByteArray(entry.size.toInt())
                    var filled = 0
                    while (filled < out.size && !inflater.finished()) {
                        val count = inflater.inflate(out, filled, out.size - filled)
                        if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                            break
                        }
                        filled += count
                    }
                    out.copyOf(filled)
                } finally {
                    inflater.end()
                }
            }
        }
    }

    fun hasCompressed(file: File): Boolean = entries(file).any { !it.name.endsWith('/') && it.method != STORED }

    private fun entries(file: File): List<Entry> = RandomAccessFile(file, "r").use { handle ->
        val length = handle.length()
        val tailSize = minOf(length, (EOCD_SIZE + MAX_COMMENT).toLong()).toInt()
        val tail = ByteArray(tailSize)
        handle.seek(length - tailSize)
        handle.readFully(tail)
        val tailBuffer = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        val eocd = (tailSize - EOCD_SIZE downTo 0).firstOrNull { tailBuffer.getInt(it) == EOCD }
            ?: throw IOException("no end of central directory: ${file.path}")
        var count = tailBuffer.getShort(eocd + 10).toLong() and 0xFFFF
        var size = tailBuffer.getInt(eocd + 12).toLong() and 0xFFFFFFFFL
        var offset = tailBuffer.getInt(eocd + 16).toLong() and 0xFFFFFFFFL
        val locator = eocd - 20
        if (locator >= 0 && tailBuffer.getInt(locator) == ZIP64_LOCATOR) {
            val record = ByteArray(56)
            handle.seek(tailBuffer.getLong(locator + 8))
            handle.readFully(record)
            val zip64 = ByteBuffer.wrap(record).order(ByteOrder.LITTLE_ENDIAN)
            if (zip64.getInt(0) == ZIP64_EOCD) {
                count = zip64.getLong(32)
                size = zip64.getLong(40)
                offset = zip64.getLong(48)
            }
        }
        if (size > Int.MAX_VALUE || offset + size > length) {
            throw IOException("bad central directory: ${file.path}")
        }
        val directory = ByteArray(size.toInt())
        handle.seek(offset)
        handle.readFully(directory)
        val buffer = ByteBuffer.wrap(directory).order(ByteOrder.LITTLE_ENDIAN)
        val entries = ArrayList<Entry>(minOf(count, 100_000L).toInt())
        var position = 0
        while (position + 46 <= directory.size && buffer.getInt(position) == CENTRAL) {
            val method = buffer.getShort(position + 10).toInt() and 0xFFFF
            var compressedSize = buffer.getInt(position + 20).toLong() and 0xFFFFFFFFL
            var uncompressedSize = buffer.getInt(position + 24).toLong() and 0xFFFFFFFFL
            var localOffset = buffer.getInt(position + 42).toLong() and 0xFFFFFFFFL
            val nameLength = buffer.getShort(position + 28).toInt() and 0xFFFF
            val extraLength = buffer.getShort(position + 30).toInt() and 0xFFFF
            val commentLength = buffer.getShort(position + 32).toInt() and 0xFFFF
            if (position + 46 + nameLength + extraLength > directory.size) {
                break
            }
            // A zip past 4 GiB (Zip64): a size or offset that does not fit in 32 bits is 0xFFFFFFFF here and
            // the real one is in the Zip64 extra field (0x0001), in this order, only for the fields that overflowed
            var extra = position + 46 + nameLength
            val extraEnd = extra + extraLength
            while (extra + 4 <= extraEnd) {
                val id = buffer.getShort(extra).toInt() and 0xFFFF
                val dataSize = buffer.getShort(extra + 2).toInt() and 0xFFFF
                if (id == ZIP64_EXTRA) {
                    var field = extra + 4
                    val fieldEnd = minOf(field + dataSize, extraEnd)
                    if (uncompressedSize == 0xFFFFFFFFL && field + 8 <= fieldEnd) {
                        uncompressedSize = buffer.getLong(field)
                        field += 8
                    }
                    if (compressedSize == 0xFFFFFFFFL && field + 8 <= fieldEnd) {
                        compressedSize = buffer.getLong(field)
                        field += 8
                    }
                    if (localOffset == 0xFFFFFFFFL && field + 8 <= fieldEnd) {
                        localOffset = buffer.getLong(field)
                    }
                    break
                }
                extra += 4 + dataSize
            }
            entries += Entry(String(directory, position + 46, nameLength, Charsets.ISO_8859_1), method, compressedSize, uncompressedSize, localOffset)
            position += 46 + nameLength + extraLength + commentLength
        }
        entries
    }
}
