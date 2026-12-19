package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.library.ZipNames
import java.io.Closeable
import java.io.File
import java.io.InputStream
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
    private val handle = RomFiles.random(file)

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

/** An entry of a zip, local (through ZipFile) or on a network share (through [ZipNames], as ZipFile needs a local path). */
class ZipEntrySource(private val file: File, private val entryName: String) : ByteSource {
    private val zip = if (RomFiles.isNetwork(file)) null else ZipFile(file)
    private val entry = zip?.let { it.getEntry(entryName) ?: throw java.io.IOException("$entryName not found") }
    private var stream: InputStream? = null
    private var position = 0L

    override val length: Long = entry?.size
        ?: ZipNames.items(file).firstOrNull { it.name == entryName }?.size
        ?: throw java.io.IOException("$entryName not found")

    private fun openEntry(): InputStream = if (zip != null && entry != null) zip.getInputStream(entry) else ZipNames.open(file, entryName)

    override fun read(offset: Long, size: Int): ByteArray {
        if (offset < position || stream == null) {
            stream?.close()
            stream = openEntry()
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
        zip?.close()
    }
}

internal fun ByteArray.u8(offset: Int): Int = this[offset].toInt() and 0xFF

internal fun ByteArray.u16le(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8)

/** The 32 bits as they are (signed), for magics and flag bits; [u32le] is the unsigned value. */
internal fun ByteArray.i32le(offset: Int): Int = u8(offset) or (u8(offset + 1) shl 8) or (u8(offset + 2) shl 16) or (u8(offset + 3) shl 24)

internal fun ByteArray.u32le(offset: Int): Long = i32le(offset).toLong() and 0xFFFFFFFFL

internal fun ByteArray.u64le(offset: Int): Long = u32le(offset) or (u32le(offset + 4) shl 32)

internal fun ByteArray.u16be(offset: Int): Int = (u8(offset) shl 8) or u8(offset + 1)

/** The 32 bits as they are (signed), for magics and flag bits; [u32be] is the unsigned value. */
internal fun ByteArray.i32be(offset: Int): Int = (u8(offset) shl 24) or (u8(offset + 1) shl 16) or (u8(offset + 2) shl 8) or u8(offset + 3)

internal fun ByteArray.u32be(offset: Int): Long = i32be(offset).toLong() and 0xFFFFFFFFL

internal fun ByteArray.u64be(offset: Int): Long = (u32be(offset) shl 32) or u32be(offset + 4)

internal fun ByteArray.ascii(offset: Int, size: Int): String? {
    if (offset < 0 || this.size < offset + size) {
        return null
    }
    return String(this, offset, size, Charsets.ISO_8859_1)
}
