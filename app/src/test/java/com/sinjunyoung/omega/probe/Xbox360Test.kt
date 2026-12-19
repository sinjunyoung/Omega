package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Xbox360Test {
    private class Bytes(private val data: ByteArray) : ByteSource {
        override val length: Long get() = data.size.toLong()

        override fun read(offset: Long, size: Int): ByteArray =
            data.copyOfRange(offset.toInt(), minOf(data.size, offset.toInt() + size))

        override fun close() {}
    }

    private fun be32(data: ByteArray, offset: Int, value: Long) {
        for (index in 0..3) data[offset + index] = ((value shr (24 - 8 * index)) and 0xFF).toByte()
    }

    private fun le32(data: ByteArray, offset: Int, value: Long) {
        for (index in 0..3) data[offset + index] = ((value shr (8 * index)) and 0xFF).toByte()
    }

    // An XEX2 header with three optional headers, the execution info (key 0x00040006) last, pointing at 0x300.
    private fun xex(titleId: Long): ByteArray {
        val data = ByteArray(Xbox360.XEX_PROBE_BYTES)
        "XEX2".toByteArray().copyInto(data)
        be32(data, 0x14, 3)
        be32(data, 0x18, 0x000002FF)
        be32(data, 0x1C, 0x400)
        be32(data, 0x20, 0x00010001)
        be32(data, 0x24, 0x82000000)
        be32(data, 0x28, 0x00040006)
        be32(data, 0x2C, 0x300)
        be32(data, 0x300 + 0x0C, titleId)
        return data
    }

    // A CON package header: content type, title ID, title name, display name and a PNG thumbnail where stfs_xbox.h has them.
    private fun container(contentType: Long, titleId: Long, title: String): ByteArray {
        val data = ByteArray(0x171A + 16)
        "CON ".toByteArray().copyInto(data)
        be32(data, 0x344, contentType)
        be32(data, 0x360, titleId)
        "Display".toByteArray(Charsets.UTF_16BE).copyInto(data, 0x411)
        title.toByteArray(Charsets.UTF_16BE).copyInto(data, 0x1691)
        be32(data, 0x1712, 16)
        byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10).copyInto(data, 0x171A)
        return data
    }

    @Test
    fun readsTheTitleIdOfAnExecutable() {
        assertEquals("4D5307E6", Xbox360.xexTitleId(xex(0x4D5307E6)))
        assertEquals("0000ABCD", Xbox360.xexTitleId(xex(0xABCD)))
        assertNull(Xbox360.xexTitleId(ByteArray(0x100)))
    }

    @Test
    fun readsGamePackagesOnly() {
        val game = Xbox360.readPackage(Bytes(container(0x00007000, 0x415607E6, "Halo 3")))
        assertEquals("415607E6", game?.titleId)
        assertEquals("Halo 3", game?.title)
        assertEquals(16, game?.thumbnail?.size)
        assertEquals("58410954", Xbox360.readPackage(Bytes(container(0x000D0000, 0x58410954, "Arcade")))?.titleId)
        // A title update and DLC are not games
        assertNull(Xbox360.readPackage(Bytes(container(0x000B0000, 0x415607E6, "Update"))))
        assertNull(Xbox360.readPackage(Bytes(container(0x00000002, 0x415607E6, "DLC"))))
    }

    @Test
    fun knowsPackagesByTheirPath() {
        assertTrue(Xbox360.isPackagePath(File("/roms/x360/Halo 3/ABCDEF0123ABCDEF0123ABCDEF0123ABCDEF0123")))
        assertTrue(Xbox360.isPackagePath(File("/roms/x360/415607E6/00007000/Halo3")))
        assertFalse(Xbox360.isPackagePath(File("/roms/x360/Halo 3.iso")))
        assertFalse(Xbox360.isPackagePath(File("/roms/x360/README")))
        val data = File("/roms/x360/ABC.data")
        assertTrue(Xbox360.isPackageData(data, setOf("abc")))
        assertFalse(Xbox360.isPackageData(data, setOf("abd")))
    }

    // An XDBF with the default language (XSTC), English and Korean string tables and the title icon, as xdbf_io.h lays it out.
    private fun xdbf(): ByteArray {
        fun be16(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())
        fun be32(value: Long) = ByteArray(4) { ((value shr (24 - 8 * it)) and 0xFF).toByte() }
        fun table(title: String): ByteArray {
            val text = title.toByteArray(Charsets.UTF_8)
            return "XSTR".toByteArray() + be32(1) + be32(0) + be16(2) + be16(0x10) + be16(1) + byteArrayOf(0x41) +
                be16(0x8000) + be16(text.size) + text
        }
        val icon = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0)
        val parts = listOf(
            Triple(1, 0x58535443L, "XSTC".toByteArray() + be32(1) + be32(4) + be32(1)),
            Triple(3, 1L, table("Halo 3")),
            Triple(3, 7L, table("헤일로 3")),
            Triple(2, 0x8000L, icon),
        )
        val entries = ArrayList<Byte>()
        val data = ArrayList<Byte>()
        for ((section, id, bytes) in parts) {
            entries += be16(section).toList() + be32(id shr 32).toList() + be32(id and 0xFFFFFFFFL).toList() + be32(data.size.toLong()).toList() + be32(bytes.size.toLong()).toList()
            data += bytes.toList()
        }
        return "XDBF".toByteArray() + be32(0x10000) + be32(parts.size.toLong()) + be32(parts.size.toLong()) + be32(1) + be32(1) +
            entries.toByteArray() + be32(data.size.toLong()) + be32(0) + data.toByteArray()
    }

    @Test
    fun readsTheTitleAndIconOfAnXdbfKoreanFirst() {
        val title = XexTitle.xdbf(xdbf())
        assertEquals("헤일로 3", title?.name)
        assertEquals(9, title?.icon?.size)
        assertNull(XexTitle.xdbf(ByteArray(32)))
    }

    @Test
    fun readsAnXgd2Disc() {
        val partition = 0xFD90000L / 2048
        val sectors = HashMap<Long, ByteArray>()
        val volume = ByteArray(2048)
        "MICROSOFT*XBOX*MEDIA".toByteArray().copyInto(volume)
        "MICROSOFT*XBOX*MEDIA".toByteArray().copyInto(volume, 0x7EC)
        le32(volume, 20, 100)
        le32(volume, 24, 2048)
        sectors[partition + 32] = volume
        val root = ByteArray(2048) { 0xFF.toByte() }
        root.fill(0, 0, 4)
        le32(root, 4, 200)
        le32(root, 8, 0x10000)
        root[12] = 0
        root[13] = Xbox360.DEFAULT_XEX.length.toByte()
        Xbox360.DEFAULT_XEX.toByteArray().copyInto(root, 14)
        sectors[partition + 100] = root
        val executable = xex(0x4D5307E6)
        for (index in 0 until Xbox360.XEX_PROBE_BYTES / 2048) {
            sectors[partition + 200 + index] = executable.copyOfRange(index * 2048, (index + 1) * 2048)
        }
        val image = object : DiscImage {
            override fun sector(lba: Long): ByteArray? = sectors[lba] ?: if (lba < partition + 400) ByteArray(2048) else null

            override fun close() {}
        }
        val disc = XboxDisc.read(image)
        assertEquals(GameSystem.XBOX360, disc?.system)
        assertEquals("4D5307E6", disc?.serial)
    }
}
