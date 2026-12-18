package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.library.RandomReader
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.ScanLog
import java.io.File
import java.util.zip.Inflater

object NintendoDisc {
    val extensions = setOf("iso", "gcm", "rvz", "wia", "gcz", "ciso", "wbfs")

    private const val WII_MAGIC = 0x5D1C9EA3L
    private const val GAMECUBE_MAGIC = 0xC2339F3DL
    private const val GCZ_MAGIC = 0xB10BC001L
    private const val HEADER_SIZE = 0x20
    private val gameId = Regex("^[A-Z0-9]{4}")

    private val memo = ProbeMemo()

    fun probe(file: File): DiscInfo? = memo.get(file) { probeFile(file) }

    private fun probeFile(file: File): DiscInfo? = try {
        RomFiles.random(file).use { handle ->
            if (file.extension.equals("wad", ignoreCase = true)) {
                return wad(handle)
            }
            val header = when (file.extension.lowercase()) {
                "rvz", "wia" -> wia(handle)
                "gcz" -> gcz(handle)
                "ciso" -> ciso(handle)
                "wbfs" -> wbfs(handle)
                else -> read(handle, 0, HEADER_SIZE)
            } ?: return null
            val system = when {
                header.u32be(0x18) == WII_MAGIC -> GameSystem.WII
                header.u32be(0x1C) == GAMECUBE_MAGIC -> GameSystem.GC
                file.extension.equals("wbfs", ignoreCase = true) -> GameSystem.WII
                else -> return null
            }
            val code = header.ascii(0, 4)?.uppercase()?.takeIf { gameId.matches(it) }
            DiscInfo(system, code)
        }
    } catch (e: Exception) {
        ScanLog.failed("disc probe", file, e)
        null
    }

    private fun read(handle: RandomReader, offset: Long, size: Int): ByteArray? {
        if (offset < 0 || offset + size > handle.length()) {
            return null
        }
        val buffer = ByteArray(size)
        handle.seek(offset)
        handle.readFully(buffer)
        return buffer
    }

    /**
     * A WiiWare, Virtual Console or channel WAD: a 0x20-byte header with the section sizes, then the certificates, ticket
     * and TMD, each from a 0x40 boundary. The low half of the TMD's title ID (FAAE in 00010001-46414145) is the 4-character
     * game ID GameTDB and the game DB use for it.
     */
    private fun wad(handle: RandomReader): DiscInfo? {
        val header = read(handle, 0, 0x20) ?: return null
        if (header.u32be(0) != 0x20L) {
            return null
        }
        val certificates = header.u32be(0x08)
        val ticket = header.u32be(0x10)
        val tmd = header.u32be(0x14)
        if (tmd < 0x1E4) {
            return null
        }
        val tmdOffset = align(0x20) + align(certificates) + align(ticket)
        val titleId = read(handle, tmdOffset + 0x18C, 8) ?: return null
        val code = titleId.ascii(4, 4)?.uppercase()?.takeIf { gameId.matches(it) }
        return DiscInfo(GameSystem.WII, code)
    }

    private fun align(size: Long): Long = (size + 0x3F) and 0x3FL.inv()

    private fun wia(handle: RandomReader): ByteArray? {
        val magic = read(handle, 0, 4)?.ascii(0, 3) ?: return null
        if (magic != "WIA" && magic != "RVZ") {
            return null
        }
        return read(handle, 0x58, HEADER_SIZE)
    }

    private fun gcz(handle: RandomReader): ByteArray? {
        val header = read(handle, 0, 0x20) ?: return null
        if (header.u32le(0) != GCZ_MAGIC) {
            return null
        }
        val blockSize = header.u32le(0x18).toInt()
        val blocks = header.u32le(0x1C).toInt()
        if (blocks <= 0 || blockSize <= 0 || blockSize > 4 * 1024 * 1024) {
            return null
        }
        val pointers = read(handle, 0x20, 16) ?: return null
        val first = pointers.u32le(0) or (pointers.u32le(4) shl 32)
        val uncompressed = first and (1L shl 63) != 0L
        val start = first and (1L shl 63).inv()
        val next = if (blocks > 1) (pointers.u32le(8) or (pointers.u32le(12) shl 32)) and (1L shl 63).inv() else header.u32le(8) or (header.u32le(12) shl 32)
        val dataStart = 0x20L + blocks * 8L + blocks * 4L
        val size = (next - start).coerceIn(0, blockSize.toLong() * 2).toInt()
        val block = read(handle, dataStart + start, size) ?: return null
        if (uncompressed) {
            return block.copyOf(HEADER_SIZE)
        }
        val inflater = Inflater()
        return try {
            inflater.setInput(block)
            val output = ByteArray(HEADER_SIZE)
            inflater.inflate(output)
            output
        } finally {
            inflater.end()
        }
    }

    private fun ciso(handle: RandomReader): ByteArray? {
        val header = read(handle, 0, 8) ?: return null
        if (header.ascii(0, 4) != "CISO") {
            return null
        }
        return read(handle, 0x8000, HEADER_SIZE)
    }

    private fun wbfs(handle: RandomReader): ByteArray? {
        val header = read(handle, 0, 12) ?: return null
        if (header.ascii(0, 4) != "WBFS") {
            return null
        }
        val sectorShift = header.u8(8)
        if (sectorShift !in 9..16) {
            return null
        }
        return read(handle, 1L shl sectorShift, HEADER_SIZE)
    }

    private fun ByteArray.u32be(offset: Int): Long =
        (u8(offset).toLong() shl 24) or (u8(offset + 1).toLong() shl 16) or (u8(offset + 2).toLong() shl 8) or u8(offset + 3).toLong()
}
