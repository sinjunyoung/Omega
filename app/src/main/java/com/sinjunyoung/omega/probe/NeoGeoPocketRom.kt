package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem

/**
 * Neo Geo Pocket ROMs open with a 64-byte header: the SNK licence text (0x00-0x1B), the start address, the catalog
 * number as a little-endian word at 0x20, the sub-catalog (revision) at 0x22, the color flag at 0x23 and a 12-byte
 * name. The serial the No-Intro dat lists is that catalog number in hex (Dokodemo Mahjong, catalog 51, is "0033";
 * NeoPop's ROM fixes match the same numbers), and Korean patches keep the header, so it identifies them where the CRC
 * cannot.
 *
 * The extension does not tell mono from color: Korean patches of color games are often named .ngp (KOF R-2, SNK Gals'
 * Fighters), so the system comes from the color flag, which is also what the cores go by.
 */
object NeoGeoPocketRom {
    val extensions: Set<String> = GameSystem.NGP.extensions + GameSystem.NGPC.extensions

    private const val HEADER = 0x40
    private const val COLOR = 0x10
    private val LICENCES = listOf("COPYRIGHT BY SNK CORPORATION", " LICENSED BY SNK CORPORATION")

    /** NGPC when the header has the color flag, NGP when it does not, null when the file has no SNK header. */
    fun system(source: ByteSource): GameSystem? {
        val header = read(source) ?: return null
        return if ((header[0x23].toInt() and COLOR) != 0) GameSystem.NGPC else GameSystem.NGP
    }

    fun header(source: ByteSource): CartridgeHeader {
        val header = read(source) ?: return CartridgeHeader()
        val catalog = (header[0x20].toInt() and 0xFF) or ((header[0x21].toInt() and 0xFF) shl 8)
        return CartridgeHeader(code = "%04X".format(catalog), version = (header[0x22].toInt() and 0xFF).toString())
    }

    private fun read(source: ByteSource): ByteArray? {
        if (source.length < HEADER) {
            return null
        }
        val header = source.read(0, HEADER)
        if (header.size < HEADER) {
            return null
        }
        val licence = String(header, 0, LICENCES[0].length, Charsets.ISO_8859_1)
        return header.takeIf { licence in LICENCES }
    }
}
