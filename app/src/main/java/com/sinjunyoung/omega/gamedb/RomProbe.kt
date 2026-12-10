package com.sinjunyoung.omega.gamedb

import com.sinjunyoung.omega.library.RomEntry
import java.io.File
import java.io.InputStream
import java.util.zip.CRC32
import java.util.zip.ZipFile

data class RomProbe(val header: ByteArray, val crc32: Long?) {
    companion object {
        private const val HEADER_SIZE = 0x200
        private const val MAX_CRC_SIZE = 64L * 1024 * 1024

        fun read(rom: RomEntry): RomProbe {
            val entryName = rom.archiveEntry
            return if (entryName != null) readArchive(rom.file, entryName) else readFile(rom.file)
        }

        private fun readArchive(archive: File, entryName: String): RomProbe =
            ZipFile(archive).use { zip ->
                val entry = zip.getEntry(entryName)
                val header = zip.getInputStream(entry).use { readHeader(it) }
                RomProbe(header, entry.crc.takeIf { it >= 0 })
            }

        private fun readFile(file: File): RomProbe {
            val header = file.inputStream().use { readHeader(it) }
            val crc = if (file.length() <= MAX_CRC_SIZE) crcOf(file) else null
            return RomProbe(header, crc)
        }

        private fun readHeader(input: InputStream): ByteArray {
            val buffer = ByteArray(HEADER_SIZE)
            var total = 0
            while (total < HEADER_SIZE) {
                val read = input.read(buffer, total, HEADER_SIZE - total)
                if (read < 0) {
                    break
                }
                total += read
            }
            return buffer.copyOf(total)
        }

        private fun crcOf(file: File): Long {
            val crc = CRC32()
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) {
                        break
                    }
                    crc.update(buffer, 0, read)
                }
            }
            return crc.value
        }
    }
}
