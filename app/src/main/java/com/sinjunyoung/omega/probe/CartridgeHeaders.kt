package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem

data class CartridgeHeader(
    val code: String? = null,
    val headerTitle: String? = null,
    val version: String = "0",
)

object CartridgeHeaders {
    private val code4 = Regex("^[A-Z0-9]{4}$")
    private val n64Magic = mapOf(
        0x80371240L to 0,
        0x37804012L to 1,
        0x40123780L to 2,
    )

    fun read(system: GameSystem, source: ByteSource): CartridgeHeader = when (system) {
        GameSystem.GB, GameSystem.GBC -> gameBoy(source.read(0, 0x150))
        GameSystem.GBA -> CartridgeHeader(code = source.read(0, 0xC0).ascii(0xAC, 4)?.takeIf { code4.matches(it) })
        GameSystem.NDS -> CartridgeHeader(code = source.read(0, 0x20).ascii(0x0C, 4)?.takeIf { code4.matches(it) })
        GameSystem.N64 -> nintendo64(source.read(0, 0x40))
        GameSystem.GENESIS -> genesis(source.read(0, 0x200))
        GameSystem.SNES -> superFamicom(source)
        GameSystem.WS, GameSystem.WSC -> WonderSwanRom.header(source)
        GameSystem.NGP, GameSystem.NGPC -> NeoGeoPocketRom.header(source)
        else -> CartridgeHeader()
    }

    fun isGenesis(header: ByteArray): Boolean = header.ascii(0x100, 4) == "SEGA"

    private fun gameBoy(header: ByteArray): CartridgeHeader {
        if (header.size < 0x150) {
            return CartridgeHeader()
        }
        val cgbFlag = header.u8(0x143)
        val code = if (cgbFlag == 0x80 || cgbFlag == 0xC0) header.ascii(0x13F, 4)?.takeIf { code4.matches(it) } else null
        val title = header.ascii(0x134, 15)?.uppercase()?.filter { it in 'A'..'Z' || it in '0'..'9' }
        return CartridgeHeader(code = code, headerTitle = title?.takeIf { it.isNotEmpty() }, version = header.u8(0x14C).toString())
    }

    private fun nintendo64(raw: ByteArray): CartridgeHeader {
        if (raw.size < 0x40) {
            return CartridgeHeader()
        }
        val magic = raw.u8(0).toLong() shl 24 or (raw.u8(1).toLong() shl 16) or (raw.u8(2).toLong() shl 8) or raw.u8(3).toLong()
        val header = when (n64Magic[magic]) {
            0 -> raw
            1 -> ByteArray(raw.size) { raw[it xor 1] }
            2 -> ByteArray(raw.size) { raw[(it and 3.inv()) or (3 - (it and 3))] }
            else -> return CartridgeHeader()
        }
        val code = header.ascii(0x3B, 4)?.takeIf { code4.matches(it) }
        return CartridgeHeader(code = code, version = header.u8(0x3F).toString())
    }

    private fun genesis(header: ByteArray): CartridgeHeader {
        if (!isGenesis(header)) {
            return CartridgeHeader()
        }
        val serial = header.ascii(0x180, 14)?.trim()?.takeIf { it.any(Char::isLetterOrDigit) }
        return CartridgeHeader(code = serial)
    }

    private fun superFamicom(source: ByteSource): CartridgeHeader {
        val copier = if (source.length % 1024 == 512L) 512L else 0L
        val candidates = listOf(0x7FC0L, 0xFFC0L, 0x40FFC0L).filter { copier + it + 0x40 <= source.length }
        val best = candidates
            .map { base -> source.read(copier + base - 0x10, 0x50) to scoreSnes(source.read(copier + base - 0x10, 0x50)) }
            .maxByOrNull { it.second }
            ?: return CartridgeHeader()
        if (best.second < 4) {
            return CartridgeHeader()
        }
        val block = best.first
        val extended = block.u8(0x10 + 0x1A) == 0x33
        val code = if (extended) block.ascii(0x02, 4)?.takeIf { code4.matches(it) } else null
        val title = block.ascii(0x10, 21)?.trim()
        return CartridgeHeader(code = code, headerTitle = title, version = block.u8(0x10 + 0x1B).toString())
    }

    private fun scoreSnes(block: ByteArray): Int {
        if (block.size < 0x50) {
            return 0
        }
        var score = 0
        val complement = block.u16le(0x10 + 0x1C)
        val checksum = block.u16le(0x10 + 0x1E)
        if ((complement xor checksum) == 0xFFFF) {
            score += 4
        }
        val map = block.u8(0x10 + 0x15)
        if (map in setOf(0x20, 0x21, 0x22, 0x23, 0x25, 0x30, 0x31, 0x32, 0x35, 0x3A)) {
            score += 2
        }
        val title = block.copyOfRange(0x10, 0x10 + 21)
        if (title.all { (it.toInt() and 0xFF) in 0x20..0x7E || (it.toInt() and 0xFF) >= 0xA0 }) {
            score += 2
        }
        if (block.u8(0x10 + 0x17) in 0x08..0x0D) {
            score += 1
        }
        return score
    }
}
