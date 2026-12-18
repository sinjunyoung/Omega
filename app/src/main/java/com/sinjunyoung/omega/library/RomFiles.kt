package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.net.NetFile
import com.sinjunyoung.omega.net.NetPaths
import com.sinjunyoung.omega.net.Smb
import com.sinjunyoung.omega.net.SmbFile
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * File access that works for local files and for files on an added Samba share ([SmbFile]): what
 * the library and the probes use in place of `File(parent, name)`, `RandomAccessFile` and `readText`.
 */
object RomFiles {
    /** The file at [path]: an [SmbFile] for a virtual network path, a plain File otherwise. */
    fun of(path: String): File = SmbFile.at(path) ?: File(path)

    /** [name] inside [parent], on the same share when [parent] is on one. */
    fun child(parent: File?, name: String): File = if (parent is SmbFile) parent.child(name) else File(parent, name)

    fun isNetwork(file: File): Boolean = file is SmbFile || NetPaths.isNetwork(file.path)

    fun random(file: File): RandomReader {
        val network = file as? SmbFile ?: SmbFile.at(file.path)
        return if (network != null) NetReader(Smb.open(network.share, network.relative)) else LocalReader(RandomAccessFile(file, "r"))
    }

    fun readBytes(file: File): ByteArray = if (isNetwork(file)) random(file).use { it.readAll() } else file.readBytes()

    fun readText(file: File): String = String(readBytes(file), Charsets.UTF_8)

    fun readLines(file: File): List<String> = readText(file).lines().let { lines ->
        // File.readLines leaves no empty line for the final line break.
        if (lines.isNotEmpty() && lines.last().isEmpty()) lines.dropLast(1) else lines
    }

    fun inputStream(file: File): InputStream = if (isNetwork(file)) RandomStream(random(file)) else file.inputStream()
}

/** The part of RandomAccessFile the probes use, for a local file or a file on a share. */
interface RandomReader : Closeable {
    fun length(): Long

    fun seek(position: Long)

    val filePointer: Long

    /** Reads up to [size] bytes; -1 at the end. */
    fun read(buffer: ByteArray, offset: Int, size: Int): Int

    fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) == 1) one[0].toInt() and 0xFF else -1
    }

    fun readFully(buffer: ByteArray, offset: Int = 0, size: Int = buffer.size) {
        var done = 0
        while (done < size) {
            val read = read(buffer, offset + done, size - done)
            if (read <= 0) {
                throw EOFException()
            }
            done += read
        }
    }

    /** A big-endian int, as RandomAccessFile.readInt. */
    fun readInt(): Int {
        val bytes = ByteArray(4)
        readFully(bytes)
        return ((bytes[0].toInt() and 0xFF) shl 24) or ((bytes[1].toInt() and 0xFF) shl 16) or
            ((bytes[2].toInt() and 0xFF) shl 8) or (bytes[3].toInt() and 0xFF)
    }

    fun readAll(): ByteArray {
        val size = length()
        if (size > Int.MAX_VALUE - 8) {
            throw OutOfMemoryError("file too large: $size")
        }
        seek(0)
        val bytes = ByteArray(size.toInt())
        readFully(bytes)
        return bytes
    }
}

private class LocalReader(private val handle: RandomAccessFile) : RandomReader {
    override fun length(): Long = handle.length()

    override fun seek(position: Long) = handle.seek(position)

    override val filePointer: Long get() = handle.filePointer

    override fun read(buffer: ByteArray, offset: Int, size: Int): Int = handle.read(buffer, offset, size)

    override fun readFully(buffer: ByteArray, offset: Int, size: Int) = handle.readFully(buffer, offset, size)

    override fun readInt(): Int = handle.readInt()

    override fun close() = handle.close()
}

private class NetReader(private val file: NetFile) : RandomReader {
    private var position = 0L

    override fun length(): Long = file.length

    override fun seek(position: Long) {
        this.position = position
    }

    override val filePointer: Long get() = position

    override fun read(buffer: ByteArray, offset: Int, size: Int): Int {
        val read = file.read(position, buffer, offset, size)
        if (read > 0) {
            position += read
        }
        return read
    }

    override fun close() = file.close()
}

private class RandomStream(private val reader: RandomReader) : InputStream() {
    override fun read(): Int = reader.read()

    override fun read(b: ByteArray, off: Int, len: Int): Int = if (len == 0) 0 else reader.read(b, off, len)

    override fun skip(n: Long): Long {
        val target = minOf(reader.length(), reader.filePointer + maxOf(0, n))
        val skipped = target - reader.filePointer
        reader.seek(target)
        return skipped
    }

    override fun available(): Int = minOf(Int.MAX_VALUE.toLong(), reader.length() - reader.filePointer).toInt()

    override fun close() = reader.close()
}
