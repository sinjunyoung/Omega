package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import java.io.Closeable
import java.io.File
import java.util.zip.Inflater

interface DiscImage : Closeable {
    fun sector(lba: Long): ByteArray?

    companion object {
        private val sync = byteArrayOf(0, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1, 0)

        fun openIso(file: File): DiscImage = openRaw(file, 0)

        /**
         * An image of raw or 2048-byte sectors whose data track starts at sector [start]. Raw 2352-byte sectors are told
         * from 2048-byte ones by the sync pattern, Mode 2 from Mode 1 by the mode byte after it; past sector 0 the track
         * follows audio, which only raw images hold.
         */
        private fun openRaw(file: File, start: Long): DiscImage {
            val head = RomFiles.random(file).use { handle ->
                ByteArray(16).also { if (handle.length() >= start * RAW + 16) { handle.seek(start * RAW); handle.readFully(it) } }
            }
            return if (head.copyOf(12).contentEquals(sync)) {
                val mode = head.u8(15)
                RawImage(file, RAW, if (mode == 2) 24 else 16, start)
            } else {
                RawImage(file, 2048, 0, start)
            }
        }

        /**
         * The first data track of a cue sheet. Most systems' discs start with it; a PC Engine CD starts with an audio
         * track, in its own file or in the same one, before the data track's INDEX 01.
         */
        fun openCue(cue: File): DiscImage? {
            var file: File? = null
            var mode: String? = null
            for (line in RomFiles.readLines(cue)) {
                val trimmed = line.trim()
                when {
                    trimmed.startsWith("FILE", ignoreCase = true) -> {
                        val name = Regex("FILE\\s+\"?(.+?)\"?\\s+\\S+$", RegexOption.IGNORE_CASE).find(trimmed)?.groupValues?.get(1)
                        file = name?.let { RomFiles.child(cue.parentFile, it) }
                        mode = null
                    }
                    trimmed.startsWith("TRACK", ignoreCase = true) -> {
                        mode = trimmed.split(Regex("\\s+")).getOrNull(2)?.uppercase()
                    }
                    trimmed.startsWith("INDEX", ignoreCase = true) && mode != null && mode != "AUDIO" -> {
                        val parts = trimmed.split(Regex("\\s+"))
                        if (parts.getOrNull(1)?.toIntOrNull() != 1) {
                            continue
                        }
                        val start = parts.getOrNull(2)?.let(::msfFrames) ?: return null
                        val data = file?.takeIf { it.isFile } ?: return null
                        return when (mode) {
                            "MODE1/2048" -> RawImage(data, 2048, 0, start)
                            "MODE1/2352" -> RawImage(data, RAW, 16, start)
                            "MODE2/2336" -> RawImage(data, 2336, 8, start)
                            "MODE2/2352" -> RawImage(data, RAW, 24, start)
                            else -> null
                        }
                    }
                }
            }
            return null
        }

        /**
         * The first data track of a CloneCD image: [TRACK n] sections give MODE (0 audio, 1 or 2 data) and INDEX 1 (the
         * track's sector in the .img, which holds raw sectors).
         */
        fun openCcd(ccd: File, image: File): DiscImage? {
            var mode: Int? = null
            var inTrack = false
            for (line in RomFiles.readLines(ccd)) {
                val trimmed = line.trim()
                if (trimmed.startsWith("[")) {
                    inTrack = trimmed.startsWith("[TRACK", ignoreCase = true)
                    mode = null
                    continue
                }
                if (!inTrack) {
                    continue
                }
                val key = trimmed.substringBefore('=').trim().uppercase()
                val value = trimmed.substringAfter('=', "").trim()
                when (key) {
                    "MODE" -> mode = value.toIntOrNull()
                    "INDEX 1" -> if (mode != null && mode != 0) {
                        return openRaw(image, value.toLongOrNull() ?: return null)
                    }
                }
            }
            return null
        }

        private fun msfFrames(msf: String): Long? {
            val parts = msf.split(':').map { it.toLongOrNull() ?: return null }
            if (parts.size != 3) {
                return null
            }
            return (parts[0] * 60 + parts[1]) * 75 + parts[2]
        }

        private const val RAW = 2352
    }
}

class RawImage(file: File, private val sectorSize: Int, private val dataOffset: Int, private val start: Long = 0) : DiscImage {
    private val handle = RomFiles.random(file)

    override fun sector(lba: Long): ByteArray? {
        val position = (start + lba) * sectorSize + dataOffset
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
