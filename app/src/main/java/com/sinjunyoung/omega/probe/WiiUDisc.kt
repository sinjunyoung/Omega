package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.library.RandomReader
import java.io.File

/**
 * The product code of a Wii U disc image. The disc header in the first sector (WUP-P-ALZP-...) is not
 * encrypted, so it is read without keys. A .wux keeps the image in sectors behind an index table, laid
 * out as Cemu's wud.cpp reads it: a 32-byte header, one 32-bit sector index per sector, then the
 * sectors from the next sector boundary.
 */
object WiiUDisc {
    private const val WUX_MAGIC_0 = 0x30585557 // "WUX0"
    private const val WUX_MAGIC_1 = 0x1099D02E
    private const val WUX_HEADER = 32L
    private const val HEADER_BYTES = 22

    fun productCode(file: File): String? = runCatching {
        RomFiles.random(file).use { handle ->
            WiiUMeta.productCode(String(readHeader(handle) ?: return null, Charsets.US_ASCII))
        }
    }.getOrNull()

    private fun readHeader(handle: RandomReader): ByteArray? {
        val start = ByteArray(32)
        if (handle.length() < start.size) {
            return null
        }
        handle.readFully(start)
        if (start.u32le(0) != WUX_MAGIC_0 || start.u32le(4) != WUX_MAGIC_1) {
            return start.copyOf(HEADER_BYTES)
        }
        val sectorSize = start.u32le(8).toLong() and 0xFFFFFFFFL
        val size = start.u64le(16)
        if (sectorSize < 0x100 || sectorSize >= 0x10000000 || size <= 0) {
            return null
        }
        val sectors = (size + sectorSize - 1) / sectorSize
        val firstSector = ByteArray(4)
        handle.seek(WUX_HEADER)
        handle.readFully(firstSector)
        val sectorArray = (WUX_HEADER + sectors * 4 + sectorSize - 1) / sectorSize * sectorSize
        val offset = sectorArray + (firstSector.u32le(0).toLong() and 0xFFFFFFFFL) * sectorSize
        if (offset + HEADER_BYTES > handle.length()) {
            return null
        }
        return ByteArray(HEADER_BYTES).also {
            handle.seek(offset)
            handle.readFully(it)
        }
    }

    private fun ByteArray.u32le(at: Int): Int =
        (this[at].toInt() and 0xFF) or ((this[at + 1].toInt() and 0xFF) shl 8) or
            ((this[at + 2].toInt() and 0xFF) shl 16) or ((this[at + 3].toInt() and 0xFF) shl 24)

    private fun ByteArray.u64le(at: Int): Long = (u32le(at).toLong() and 0xFFFFFFFFL) or (u32le(at + 4).toLong() shl 32)
}
