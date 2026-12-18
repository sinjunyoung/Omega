package com.sinjunyoung.omega.probe

/**
 * MSX cartridge ROMs carry no title or game code, only the "AB" ID that the BIOS looks for at the start of a 16 KB page.
 * Most dumps begin with it; ROMs that start at 0x0000 with BASIC-area code have it at 0x4000. It is checked so that
 * other files named .rom (BIOS dumps, arcade ROM chips) are not taken for MSX games.
 */
object MsxRom {
    val cartridgeExtensions = setOf("rom", "mx1", "mx2")

    val mediaExtensions = cartridgeExtensions + setOf("dsk", "cas")

    private const val PAGE = 0x4000L

    fun isCartridge(source: ByteSource): Boolean =
        hasId(source, 0) || source.length > PAGE && hasId(source, PAGE)

    private fun hasId(source: ByteSource, offset: Long): Boolean {
        val header = source.read(offset, 2)
        return header.size == 2 && header[0] == 'A'.code.toByte() && header[1] == 'B'.code.toByte()
    }
}
