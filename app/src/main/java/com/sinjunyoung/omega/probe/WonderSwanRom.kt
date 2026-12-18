package com.sinjunyoung.omega.probe

/**
 * WonderSwan ROMs keep their header in the last 16 bytes: publisher ID at 6, color flag at 7, game ID at 8 and version
 * at 9 (https://ws.nesdev.org/wiki/ROM_header). The catalog number Bandai printed (SWJ-BAN01B, SWJ-BANC2A), which the
 * game DB lists, is the publisher's three letters, C for a color title or 0 for a mono one, and the game ID in hex.
 * Korean patches keep this footer, so it identifies them where the CRC cannot.
 */
object WonderSwanRom {
    private const val FOOTER = 16L

    // Publisher IDs from the WSdev wiki. 0x24 (Omega Micott) is OMN there, but its catalog numbers read SWJ-OMM.
    private val PUBLISHERS = mapOf(
        0x01 to "BAN", 0x02 to "TAT", 0x03 to "TMY", 0x04 to "KEX", 0x05 to "DTE", 0x06 to "AAE", 0x07 to "MDE",
        0x08 to "NHB", 0x0A to "CCJ", 0x0B to "SUM", 0x0C to "SUN", 0x0D to "PAW", 0x0E to "BPR", 0x10 to "JLC",
        0x11 to "MGA", 0x12 to "KNM", 0x16 to "KBS", 0x17 to "BTM", 0x18 to "KGT", 0x19 to "SRV", 0x1A to "CFT",
        0x1B to "MGH", 0x1D to "BEC", 0x1E to "NAP", 0x1F to "BVL", 0x20 to "ATN", 0x21 to "KDX", 0x22 to "HAL",
        0x23 to "YKE", 0x24 to "OMM", 0x25 to "LAY", 0x26 to "KDK", 0x27 to "SHL", 0x28 to "SQR", 0x2A to "SCC",
        0x2B to "TMC", 0x2D to "NMC", 0x2E to "SES", 0x2F to "HTR", 0x31 to "VGD", 0x32 to "MGT", 0x33 to "WIZ",
        0x35 to "TAN", 0x36 to "CPC",
    )

    fun header(source: ByteSource): CartridgeHeader {
        if (source.length < FOOTER) {
            return CartridgeHeader()
        }
        val footer = source.read(source.length - FOOTER, FOOTER.toInt())
        if (footer.size < FOOTER || footer[0] != 0xEA.toByte()) {
            return CartridgeHeader()
        }
        val publisher = PUBLISHERS[footer[6].toInt() and 0xFF] ?: return CartridgeHeader()
        val color = if ((footer[7].toInt() and 1) != 0) "C" else "0"
        val code = "SWJ-$publisher$color%02X".format(footer[8].toInt() and 0xFF)
        return CartridgeHeader(code = code, version = (footer[9].toInt() and 0x7F).toString())
    }
}
