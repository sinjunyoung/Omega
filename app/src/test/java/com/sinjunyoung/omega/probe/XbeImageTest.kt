package com.sinjunyoung.omega.probe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XbeImageTest {
    private fun le32(data: ByteArray, offset: Int, value: Long) {
        for (index in 0..3) data[offset + index] = ((value shr (8 * index)) and 0xFF).toByte()
    }

    // An XPR0 with one 4x4 texture of [format] (log2 sizes 2 and 2) whose one block follows a 2048-byte header.
    private fun xpr(format: Int, block: ByteArray): ByteArray {
        val data = ByteArray(2048 + block.size)
        "XPR0".toByteArray().copyInto(data)
        le32(data, 4, data.size.toLong())
        le32(data, 8, 2048)
        le32(data, 12, 0x40001)
        le32(data, 24, (2L shl 24) or (2L shl 20) or (format.toLong() shl 8) or 0x29)
        block.copyInto(data, 2048)
        return data
    }

    @Test
    fun decodesDxt1() {
        // Color 0 pure red (0xF800), color 1 pure blue (0x001F); the first row red, the rest blue.
        val block = byteArrayOf(0x00, 0xF8.toByte(), 0x1F, 0x00, 0x00, 0x55, 0x55, 0x55)
        val pixels = XbeImage.texture(xpr(0x0C, block))!!
        assertEquals(4, pixels.width)
        assertEquals(0xFFFF0000.toInt(), pixels.argb[0])
        assertEquals(0xFF0000FF.toInt(), pixels.argb[4])
    }

    @Test
    fun decodesDxt5Alpha() {
        // Alpha 0 = 255 everywhere (all codes 0), color 0 white.
        val block = byteArrayOf(0xFF.toByte(), 0, 0, 0, 0, 0, 0, 0, 0xFF.toByte(), 0xFF.toByte(), 0, 0, 0, 0, 0, 0)
        val pixels = XbeImage.texture(xpr(0x0F, block))!!
        assertEquals(0xFFFFFFFF.toInt(), pixels.argb[15])
    }

    @Test
    fun ignoresWhatIsNotADxtTexture() {
        assertNull(XbeImage.texture(xpr(0x06, ByteArray(64))))
        assertNull(XbeImage.texture(ByteArray(64)))
    }
}
