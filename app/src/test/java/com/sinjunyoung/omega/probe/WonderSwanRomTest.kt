package com.sinjunyoung.omega.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WonderSwanRomTest {
    private class Bytes(private val data: ByteArray) : ByteSource {
        override val length: Long get() = data.size.toLong()

        override fun read(offset: Long, size: Int): ByteArray =
            data.copyOfRange(offset.toInt(), minOf(data.size, offset.toInt() + size))

        override fun close() {}
    }

    // The footer of a 64 KB image: far jump, then publisher, color flag, game ID and version as a real cartridge has them.
    private fun rom(publisher: Int, color: Int, game: Int, version: Int, jump: Int = 0xEA): Bytes {
        val data = ByteArray(0x10000)
        val footer = data.size - 16
        data[footer] = jump.toByte()
        data[footer + 6] = publisher.toByte()
        data[footer + 7] = color.toByte()
        data[footer + 8] = game.toByte()
        data[footer + 9] = version.toByte()
        return Bytes(data)
    }

    @Test
    fun readsTheCatalogNumberFromTheFooter() {
        // Footers of the Korean patches of Super Robot Taisen Compact (Rev 2) and Compact 3, which the DB lists as these.
        val mono = WonderSwanRom.header(rom(0x0E, 0, 0x01, 0x02))
        assertEquals("SWJ-BPR001", mono.code)
        assertEquals("2", mono.version)
        assertEquals("SWJ-BPRC09", WonderSwanRom.header(rom(0x0E, 1, 0x09, 0x05)).code)
        assertEquals("SWJ-BANC2A", WonderSwanRom.header(rom(0x01, 1, 0x2A, 0)).code)
        assertEquals("SWJ-OMMC03", WonderSwanRom.header(rom(0x24, 1, 0x03, 0)).code)
    }

    @Test
    fun ignoresImagesWithoutAKnownFooter() {
        assertNull(WonderSwanRom.header(rom(0x0E, 0, 0x01, 0, jump = 0)).code)
        assertNull(WonderSwanRom.header(rom(0x00, 0, 0x01, 0)).code)
        assertNull(WonderSwanRom.header(Bytes(ByteArray(8))).code)
    }
}
