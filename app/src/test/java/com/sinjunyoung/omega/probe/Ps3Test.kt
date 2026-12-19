package com.sinjunyoung.omega.probe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class Ps3Test {
    @get:Rule
    val temp = TemporaryFolder()

    private val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0)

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

    private fun file(folder: File, path: String, bytes: ByteArray = ByteArray(16)): File =
        File(folder, path).also {
            it.parentFile.mkdirs()
            it.writeBytes(bytes)
        }

    private fun discDump(name: String = "Game [BLJM60250]"): File {
        val root = temp.newFolder(name)
        file(root, "PS3_DISC.SFB", ".SFB".toByteArray() + ByteArray(0x1FC))
        file(root, "PS3_GAME/PARAM.SFO", sfo(mapOf("CATEGORY" to "DG", "TITLE" to "Game", "TITLE_09" to "게임", "TITLE_ID" to "BLJM60250")))
        file(root, "PS3_GAME/ICON0.PNG", png)
        file(root, "PS3_GAME/USRDIR/EBOOT.BIN")
        return root
    }

    @Test
    fun discDumpIsListedByItsSfb() {
        val root = discDump()
        val game = Ps3.folderGame(root.listFiles()!!)
        assertEquals(File(root, "PS3_DISC.SFB"), game)

        val info = Ps3.read(game!!)!!
        assertEquals("BLJM60250", info.titleId)
        assertEquals("게임", info.title)
        assertArrayEquals(png, info.icon)
    }

    @Test
    fun discDumpGameFolderIsNotAGameOfItsOwn() {
        val root = discDump()
        assertNull(Ps3.folderGame(File(root, "PS3_GAME").listFiles()!!))
    }

    @Test
    fun installedGameIsListedByItsParamSfo() {
        val root = temp.newFolder("NPUB30001")
        val sfo = file(root, "PARAM.SFO", sfo(mapOf("CATEGORY" to "HG", "TITLE" to "Game\nSubtitle", "TITLE_ID" to "NPUB30001")))
        file(root, "ICON0.PNG", png)
        file(root, "USRDIR/EBOOT.BIN")

        assertEquals(sfo, Ps3.folderGame(root.listFiles()!!))
        val info = Ps3.read(sfo)!!
        assertEquals("NPUB30001", info.titleId)
        assertEquals("Game Subtitle", info.title)
    }

    @Test
    fun updateIsNotAGame() {
        val root = temp.newFolder("BLJM60250-UPDATE")
        file(root, "PARAM.SFO", sfo(mapOf("CATEGORY" to "GD", "TITLE" to "Game", "TITLE_ID" to "BLJM60250")))
        file(root, "USRDIR/EBOOT.BIN")
        assertNull(Ps3.folderGame(root.listFiles()!!))
    }

    @Test
    fun folderWithoutExecutableIsNotAGame() {
        val root = temp.newFolder("NPUB30002")
        file(root, "PARAM.SFO", sfo(mapOf("CATEGORY" to "HG", "TITLE_ID" to "NPUB30002")))
        assertNull(Ps3.folderGame(root.listFiles()!!))
    }

    @Test
    fun sfbWithoutItsMagicIsNotADisc() {
        val root = temp.newFolder("Broken")
        file(root, "PS3_DISC.SFB", ByteArray(0x200))
        file(root, "PS3_GAME/PARAM.SFO", sfo(mapOf("CATEGORY" to "DG", "TITLE_ID" to "BLJM60250")))
        assertNull(Ps3.folderGame(root.listFiles()!!))
    }
}
