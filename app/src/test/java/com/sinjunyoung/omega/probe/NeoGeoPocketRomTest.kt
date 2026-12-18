package com.sinjunyoung.omega.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NeoGeoPocketRomTest {
    private class Bytes(private val data: ByteArray) : ByteSource {
        override val length: Long get() = data.size.toLong()

        override fun read(offset: Long, size: Int): ByteArray =
            data.copyOfRange(offset.toInt(), minOf(data.size, offset.toInt() + size))

        override fun close() {}
    }

    // A 64 KB image whose header has the licence text, catalog word and sub-catalog as a real cartridge has them.
    private fun rom(catalog: Int, sub: Int, licence: String = "COPYRIGHT BY SNK CORPORATION"): Bytes {
        val data = ByteArray(0x10000)
        licence.toByteArray(Charsets.ISO_8859_1).copyInto(data)
        data[0x20] = (catalog and 0xFF).toByte()
        data[0x21] = (catalog shr 8).toByte()
        data[0x22] = sub.toByte()
        return Bytes(data)
    }

    @Test
    fun readsTheCatalogNumberAsTheDatSerial() {
        // NeoPop's ROM fixes name Dokodemo Mahjong as catalog 51 and the Cool Cool Jam sample as 4660; the dat lists them as 0033 and 1234.
        val mahjong = NeoGeoPocketRom.header(rom(51, 33))
        assertEquals("0033", mahjong.code)
        assertEquals("33", mahjong.version)
        assertEquals("1234", NeoGeoPocketRom.header(rom(4660, 161)).code)
        assertEquals("0100", NeoGeoPocketRom.header(rom(0x100, 0, " LICENSED BY SNK CORPORATION")).code)
    }

    @Test
    fun ignoresImagesWithoutTheLicenceText() {
        assertNull(NeoGeoPocketRom.header(rom(51, 33, "HOMEBREW")).code)
        assertNull(NeoGeoPocketRom.header(Bytes(ByteArray(16))).code)
    }
}
