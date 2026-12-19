package com.sinjunyoung.omega.probe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class Ps3Test {
    @get:Rule
    val temp = TemporaryFolder()

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0)

    private val key = byteArrayOf(
        0x2e, 0x7b, 0x71, 0xd7.toByte(), 0xc9.toByte(), 0xc9.toByte(), 0xa1.toByte(), 0x4e,
        0xa3.toByte(), 0x22, 0x1f, 0x18, 0x88.toByte(), 0x28, 0xb8.toByte(), 0xf8.toByte(),
    )

    // A counter that carries over 64 bits within the first blocks, as a 128-bit big-endian one has to
    private val klicensee = ByteArray(16) { if (it < 8) 0x11 else 0xFF.toByte() }

    // A PARAM.SFO with UTF-8 string entries (format 0x0204), laid out as the PS3 writes it: header, index, keys, data
    private fun sfo(values: Map<String, String>): ByteArray {
        val keys = ByteArrayOutputStream()
        val data = ByteArrayOutputStream()
        val index = ByteArrayOutputStream()
        fun le16(out: ByteArrayOutputStream, value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
        }
        fun le32(out: ByteArrayOutputStream, value: Int) {
            for (shift in 0..3) out.write((value shr (8 * shift)) and 0xFF)
        }
        for ((key, value) in values) {
            val bytes = value.toByteArray(Charsets.UTF_8) + 0
            le16(index, keys.size())
            le16(index, 0x0204)
            le32(index, bytes.size)
            le32(index, bytes.size)
            le32(index, data.size())
            keys.write(key.toByteArray(Charsets.US_ASCII) + 0)
            data.write(bytes)
        }
        val keyTable = 20 + index.size()
        val dataTable = keyTable + keys.size()
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 'P'.code.toByte(), 'S'.code.toByte(), 'F'.code.toByte()))
        le32(out, 0x101)
        le32(out, keyTable)
        le32(out, dataTable)
        le32(out, values.size)
        out.write(index.toByteArray())
        out.write(keys.toByteArray())
        out.write(data.toByteArray())
        return out.toByteArray()
    }

    private fun be(data: ByteArray, at: Int, value: Long, size: Int) {
        for (index in 0 until size) data[at + index] = (value shr (8 * (size - 1 - index))).toByte()
    }

    private fun padded(bytes: ByteArray): ByteArray = bytes.copyOf((bytes.size + 15) / 16 * 16)

    // A PS3 PKG as RPCS3's package_reader reads it: the 0xC0-byte header, then the data: the file table, the names and
    // the files, each 16-byte aligned, encrypted from the start of the data
    private fun pkg(files: Map<String, ByteArray>, platform: Int = 1, release: Boolean = true): File {
        val names = files.keys.map { padded(it.toByteArray()) }
        val contents = files.values.map(::padded)
        val table = ByteArray(files.size * 32)
        var offset = table.size.toLong()
        val nameOffsets = names.map { name -> offset.also { offset += name.size } }
        val fileOffsets = contents.map { content -> offset.also { offset += content.size } }
        files.entries.forEachIndexed { index, (name, content) ->
            be(table, index * 32, nameOffsets[index], 4)
            be(table, index * 32 + 4, name.length.toLong(), 4)
            be(table, index * 32 + 8, fileOffsets[index], 8)
            be(table, index * 32 + 16, content.size.toLong(), 8)
            be(table, index * 32 + 24, 3, 4)
        }
        val plain = table + names.reduce(ByteArray::plus) + contents.reduce(ByteArray::plus)

        val header = ByteArray(0xC0)
        be(header, 0, 0x7F504B47, 4)
        be(header, 4, if (release) 0x8000 else 0, 2)
        be(header, 6, platform.toLong(), 2)
        be(header, 8, 0xC0, 4)
        be(header, 0x14, files.size.toLong(), 4)
        be(header, 0x18, (0xC0 + plain.size).toLong(), 8)
        be(header, 0x20, 0xC0, 8)
        be(header, 0x28, plain.size.toLong(), 8)
        "UP0001-NPUB30001_00-0000000000000001".toByteArray().copyInto(header, 0x30)
        ByteArray(16) { (it * 7).toByte() }.copyInto(header, 0x60)
        klicensee.copyInto(header, 0x70)

        val encrypted = if (release) {
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(klicensee))
            cipher.doFinal(plain)
        } else {
            val input = ByteArray(64)
            header.copyInto(input, 0, 0x60, 0x68)
            header.copyInto(input, 8, 0x60, 0x68)
            header.copyInto(input, 16, 0x68, 0x70)
            header.copyInto(input, 24, 0x68, 0x70)
            val sha1 = MessageDigest.getInstance("SHA-1")
            ByteArray(plain.size).also { out ->
                for (block in 0 until plain.size / 16) {
                    BigInteger.valueOf(block.toLong()).toByteArray().let { it.copyInto(input, 64 - it.size) }
                    val hash = sha1.digest(input)
                    for (byte in 0..15) out[block * 16 + byte] = (plain[block * 16 + byte].toInt() xor hash[byte].toInt()).toByte()
                }
            }
        }
        return temp.newFile().also { it.writeBytes(header + encrypted) }
    }

    private val game = mapOf("TITLE_ID" to "NPUB30001", "TITLE" to "Game\nSubtitle", "TITLE_09" to "게임", "CATEGORY" to "HG")

    @Test
    fun gamePkgIsReadOutOfItsEncryptedData() {
        // Enough files that the data runs past the first 64-bit carry of the counter
        val filler = (1..40).associate { "USRDIR/DATA$it.BIN" to ByteArray(48) { byte -> byte.toByte() } }
        val file = pkg(filler + mapOf("PARAM.SFO" to sfo(game), "ICON0.PNG" to png))

        assertEquals(true, Ps3.isGamePkg(file))
        val info = Ps3.readPkg(file)!!
        assertEquals("NPUB30001", info.titleId)
        assertEquals("게임", info.title)
        assertArrayEquals(png, info.icon)
    }

    @Test
    fun debugPkgIsReadToo() {
        val file = pkg(mapOf("PARAM.SFO" to sfo(game - "TITLE_09"), "ICON0.PNG" to png), release = false)
        val info = Ps3.readPkg(file)!!
        assertEquals("NPUB30001", info.titleId)
        assertEquals("Game Subtitle", info.title)
    }

    @Test
    fun updatePkgIsNotAGame() {
        val file = pkg(mapOf("PARAM.SFO" to sfo(game + ("CATEGORY" to "GD"))))
        assertEquals(false, Ps3.isGamePkg(file))
    }

    @Test
    fun dlcWithoutParamSfoIsNotAGame() {
        val file = pkg(mapOf("USRDIR/DLC.EDAT" to ByteArray(64)))
        assertEquals(false, Ps3.isGamePkg(file))
        assertNull(Ps3.readPkg(file))
    }

    @Test
    fun updateAndDlcAreMatchedByTheTitleIdOfTheirContentId() {
        val update = pkg(mapOf("PARAM.SFO" to sfo(game + ("CATEGORY" to "GD"))))
        val dlc = pkg(mapOf("USRDIR/DLC.EDAT" to ByteArray(64)))
        assertEquals("NPUB30001", Ps3.pkgTitleId(update))
        assertEquals("NPUB30001", Ps3.pkgTitleId(dlc))
        assertNull(Ps3.pkgTitleId(pkg(mapOf("PARAM.SFO" to sfo(game)), platform = 2)))
    }

    @Test
    fun vitaPkgIsNotAPs3One() {
        val file = pkg(mapOf("PARAM.SFO" to sfo(game)), platform = 2)
        assertEquals(false, Ps3.isGamePkg(file))
    }
}
