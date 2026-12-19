package com.sinjunyoung.omega.library

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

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
    private const val UTF8_FLAG = 0x0800

    /** A central directory past this is a broken zip, not a big one (100,000 entries with long names are ~30 MiB). */
    private const val MAX_DIRECTORY = 64L * 1024 * 1024
    private const val COMPRESSED_SLACK = 64L * 1024

    private class Entry(val name: String, val method: Int, val compressedSize: Long, val size: Long, val offset: Long, val utf8: Boolean, val raw: ByteArray, val crc: Long)

    /** An entry under the name ZipFile would give it: UTF-8 when the zip says so (flag bit 11), else ISO-8859-1. */
    class Item(val name: String, val size: Long, val crc: Long = 0L) {
        val isDirectory: Boolean get() = name.endsWith('/')
    }

    fun read(file: File): List<String> = entries(file).map { it.name }

    /** Entries of a zip on a network share, which ZipFile cannot open (it needs a local path). */
    fun items(file: File): List<Item> = entries(file).map { Item(decoded(it), it.size, it.crc) }

    /** A stream of the entry [name] (as [items] names it), read through [RomFiles] so it works on a share too. */
    fun open(file: File, name: String): InputStream {
        val entry = entries(file).firstOrNull { decoded(it) == name } ?: throw IOException("$name not found in ${file.name}")
        if (entry.method != STORED && entry.method != DEFLATED) {
            throw IOException("$name: unsupported zip method ${entry.method}")
        }
        val reader = RomFiles.random(file)
        try {
            val header = ByteArray(LOCAL_SIZE)
            reader.seek(entry.offset)
            reader.readFully(header)
            val local = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            if (local.getInt(0) != LOCAL) {
                throw IOException("bad local header: ${file.path}")
            }
            val start = entry.offset + LOCAL_SIZE + (local.getShort(26).toInt() and 0xFFFF) + (local.getShort(28).toInt() and 0xFFFF)
            val raw = RangeStream(reader, start, entry.compressedSize)
            if (entry.method == STORED) {
                return raw
            }
            val inflater = Inflater(true)
            return object : InflaterInputStream(raw, inflater, 64 * 1024) {
                override fun close() {
                    super.close()
                    inflater.end()
                }
            }
        } catch (e: Exception) {
            reader.close()
            throw e
        }
    }

    private fun decoded(entry: Entry): String = if (entry.utf8) String(entry.raw, Charsets.UTF_8) else entry.name

    /** [length] bytes of [reader] from [start]; closing it closes the reader. */
    private class RangeStream(private val reader: RandomReader, start: Long, length: Long) : InputStream() {
        private var position = start
        private val end = start + length

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) == 1) one[0].toInt() and 0xFF else -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) {
                return 0
            }
            if (position >= end) {
                return -1
            }
            reader.seek(position)
            val count = reader.read(b, off, minOf(len.toLong(), end - position).toInt())
            if (count > 0) {
                position += count
            }
            return count
        }

        override fun close() = reader.close()
    }

    /** Bytes of the first entry whose raw (ISO-8859-1) name matches, or null; read here and not through ZipFile, which refuses zips with duplicate names. */
    fun readEntry(file: File, limit: Int, matches: (String) -> Boolean): ByteArray? {
        val entry = entries(file).firstOrNull { !it.name.endsWith('/') && matches(it.name) } ?: return null
        // The compressed size is read into memory whole: a broken entry claiming gigabytes was an OutOfMemoryError, which
        // the scan's catch (Exception) does not stop. Deflate never grows data by more than a few bytes a block
        if (entry.size > limit || entry.compressedSize > limit.toLong() + COMPRESSED_SLACK || (entry.method != STORED && entry.method != DEFLATED)) {
            return null
        }
        return RomFiles.random(file).use { handle ->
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

    private fun entries(file: File): List<Entry> = RomFiles.random(file).use { handle ->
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
        if (size > MAX_DIRECTORY || offset < 0 || offset + size > length) {
            throw IOException("bad central directory: ${file.path}")
        }
        val directory = ByteArray(size.toInt())
        handle.seek(offset)
        handle.readFully(directory)
        val buffer = ByteBuffer.wrap(directory).order(ByteOrder.LITTLE_ENDIAN)
        val entries = ArrayList<Entry>(minOf(count, 100_000L).toInt())
        var position = 0
        while (position + 46 <= directory.size && buffer.getInt(position) == CENTRAL) {
            val flags = buffer.getShort(position + 8).toInt() and 0xFFFF
            val method = buffer.getShort(position + 10).toInt() and 0xFFFF
            val crc = buffer.getInt(position + 16).toLong() and 0xFFFFFFFFL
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
            entries += Entry(
                String(directory, position + 46, nameLength, Charsets.ISO_8859_1),
                method,
                compressedSize,
                uncompressedSize,
                localOffset,
                flags and UTF8_FLAG != 0,
                directory.copyOfRange(position + 46, position + 46 + nameLength),
                crc,
            )
            position += 46 + nameLength + extraLength + commentLength
        }
        entries
    }
}
