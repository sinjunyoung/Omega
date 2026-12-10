package com.sinjunyoung.omega.gamedb

import com.sinjunyoung.omega.core.GameSystem

object HeaderCodes {
    private val VALID = Regex("^[A-Z0-9]{4}$")

    fun codeFor(system: GameSystem, header: ByteArray): String? = when (system) {
        GameSystem.GBA -> ascii(header, 0xAC, 4)
        GameSystem.NDS -> ascii(header, 0x0C, 4)
        GameSystem.GB, GameSystem.GBC -> gameBoyCode(header)
        else -> null
    }?.takeIf { VALID.matches(it) }

    private fun gameBoyCode(header: ByteArray): String? {
        if (header.size <= 0x143) {
            return null
        }
        val cgbFlag = header[0x143].toInt() and 0xFF
        return if (cgbFlag == 0x80 || cgbFlag == 0xC0) ascii(header, 0x13F, 4) else null
    }

    private fun ascii(header: ByteArray, offset: Int, length: Int): String? {
        if (header.size < offset + length) {
            return null
        }
        return String(header, offset, length, Charsets.US_ASCII)
    }
}
