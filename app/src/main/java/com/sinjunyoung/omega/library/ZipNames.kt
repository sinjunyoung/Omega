package com.sinjunyoung.omega.library

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

object ZipNames {
    private const val EOCD = 0x06054b50
    private const val ZIP64_LOCATOR = 0x07064b50
    private const val ZIP64_EOCD = 0x06064b50
    private const val CENTRAL = 0x02014b50
    private const val EOCD_SIZE = 22
    private const val MAX_COMMENT = 0xFFFF
    private const val STORED = 0

    private class Entry(val name: String, val method: Int)

    fun read(file: File): List<String> = entries(file).map { it.name }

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
            val nameLength = buffer.getShort(position + 28).toInt() and 0xFFFF
            val extraLength = buffer.getShort(position + 30).toInt() and 0xFFFF
            val commentLength = buffer.getShort(position + 32).toInt() and 0xFFFF
            if (position + 46 + nameLength > directory.size) {
                break
            }
            entries += Entry(String(directory, position + 46, nameLength, Charsets.ISO_8859_1), method)
            position += 46 + nameLength + extraLength + commentLength
        }
        entries
    }
}
