package com.sinjunyoung.omega.probe

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.zip.ZipFile

interface ByteSource : Closeable {
    val length: Long

    fun read(offset: Long, size: Int): ByteArray

    companion object {
        fun open(file: File, archiveEntry: String?): ByteSource =
            if (archiveEntry != null) ZipEntrySource(file, archiveEntry) else FileSource(file)
    }
}

class FileSource(file: File) : ByteSource {
    private val handle = RandomAccessFile(file, "r")

    override val length: Long = handle.length()

    override fun read(offset: Long, size: Int): ByteArray {
        if (offset >= length || size <= 0) {
            return ByteArray(0)
        }
        val buffer = ByteArray(minOf(size.toLong(), length - offset).toInt())
        handle.seek(offset)
        handle.readFully(buffer)
        return buffer
    }

    override fun close() = handle.close()
}

class ZipEntrySource(file: File, entryName: String) : ByteSource {
    private val zip = ZipFile(file)
    private val entry = zip.getEntry(entryName) ?: throw java.io.IOException("$entryName not found")
    private var stream: InputStream? = null
    private var position = 0L

    override val length: Long = entry.size

    override fun read(offset: Long, size: Int): ByteArray {
        if (offset < position || stream == null) {
            stream?.close()
            stream = zip.getInputStream(entry)
            position = 0
        }
        val input = stream ?: return ByteArray(0)
        var toSkip = offset - position
        while (toSkip > 0) {
            val skipped = input.skip(toSkip)
            if (skipped <= 0) {
                if (input.read() < 0) {
                    return ByteArray(0)
                }
                toSkip -= 1
                position += 1
            } else {
                toSkip -= skipped
                position += skipped
            }
        }
        val buffer = ByteArray(size)
        var total = 0
        while (total < size) {
            val read = input.read(buffer, total, size - total)
            if (read < 0) {
                break
            }
            total += read
        }
        position += total
        return if (total == size) buffer else buffer.copyOf(total)
    }

    override fun close() {
        stream?.close()
        zip.close()
    }
}

internal fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xFF

internal fun ByteArray.u16le(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

internal fun ByteArray.u32le(offset: Int): Long =
    (u8(offset).toLong()) or (u8(offset + 1).toLong() shl 8) or (u8(offset + 2).toLong() shl 16) or (u8(offset + 3).toLong() shl 24)

internal fun ByteArray.ascii(offset: Int, size: Int): String? {
    if (offset < 0 || this.size < offset + size) {
        return null
    }
    return String(this, offset, size, Charsets.ISO_8859_1)
}
