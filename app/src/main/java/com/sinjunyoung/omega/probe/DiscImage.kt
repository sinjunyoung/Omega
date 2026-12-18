package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import java.io.Closeable
import java.io.File
import java.util.zip.Inflater

interface DiscImage : Closeable {
    fun sector(lba: Long): ByteArray?

    companion object {
        private val sync = byteArrayOf(0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0)

        fun openIso(file: File): DiscImage {
            val head = RomFiles.random(file).use { handle ->
                ByteArray(16).also { if (handle.length() >= 16) handle.readFully(it) }
            }
            return if (head.copyOf(12).contentEquals(sync)) {
                val mode = head.u8(15)
                RawImage(file, 2352, if (mode == 2) 24 else 16)
            } else {
                RawImage(file, 2048, 0)
            }
        }

        fun openCue(cue: File): DiscImage? {
            var dataFile: File? = null
            var mode: String? = null
            for (line in RomFiles.readLines(cue)) {
                val trimmed = line.trim()
                if (trimmed.startsWith("FILE", ignoreCase = true) && dataFile == null) {
                    val name = Regex("FILE\\s+\"?(.+?)\"?\\s+\\S+$", RegexOption.IGNORE_CASE).find(trimmed)?.groupValues?.get(1)
                    dataFile = name?.let { RomFiles.child(cue.parentFile, it) }
                } else if (trimmed.startsWith("TRACK", ignoreCase = true) && mode == null) {
                    mode = trimmed.split(Regex("\\s+")).getOrNull(2)?.uppercase()
                }
            }
            val file = dataFile?.takeIf { it.isFile } ?: return null
            return when (mode) {
                "MODE1/2048" -> RawImage(file, 2048, 0)
                "MODE1/2352" -> RawImage(file, 2352, 16)
                "MODE2/2336" -> RawImage(file, 2336, 8)
                "MODE2/2352" -> RawImage(file, 2352, 24)
                else -> null
            }
        }
    }
}

class RawImage(file: File, private val sectorSize: Int, private val dataOffset: Int) : DiscImage {
    private val handle = RomFiles.random(file)

    override fun sector(lba: Long): ByteArray? {
        val position = lba * sectorSize + dataOffset
        if (position + 2048 > handle.length()) {
            return null
        }
        val buffer = ByteArray(2048)
        handle.seek(position)
        handle.readFully(buffer)
        return buffer
    }

    override fun close() = handle.close()
}

class CsoImage(file: File) : DiscImage {
    private val handle = RomFiles.random(file)
    private val blockSize: Int
    private val align: Int
    private val blocks: Int

    init {
        val header = ByteArray(24)
        handle.readFully(header)
        require(header.ascii(0, 4) == "CISO") { "Not a CSO image" }
        val total = header.u32le(8) or (header.u32le(12) shl 32)
        blockSize = header.u32le(16).toInt()
        align = header.u8(21)
        blocks = (total / blockSize).toInt()
    }

    override fun sector(lba: Long): ByteArray? {
        if (blockSize != 2048 || lba < 0 || lba >= blocks) {
            return null
        }
        val index = ByteArray(8)
        handle.seek(24 + lba * 4)
        handle.readFully(index)
        val first = index.u32le(0)
        val second = index.u32le(4)
        val plain = first and 0x80000000L != 0L
        val start = (first and 0x7FFFFFFFL) shl align
        val end = (second and 0x7FFFFFFFL) shl align
        val compressed = ByteArray((end - start).toInt().coerceIn(0, blockSize * 2))
        handle.seek(start)
        handle.readFully(compressed)
        if (plain) {
            return compressed.copyOf(2048)
        }
        val inflater = Inflater(true)
        return try {
            inflater.setInput(compressed)
            val output = ByteArray(2048)
            inflater.inflate(output)
            output
        } finally {
            inflater.end()
        }
    }

    override fun close() = handle.close()
}
