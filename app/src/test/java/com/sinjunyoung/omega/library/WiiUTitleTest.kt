package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.probe.WiiUDisc
import com.sinjunyoung.omega.probe.WiiUMeta
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WiiUTitleTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("omega-wiiu").toFile()
        LocalBoxart.clear()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(path: String, text: String = "x"): File =
        File(root, path).apply {
            parentFile?.mkdirs()
            writeText(text)
        }

    private fun scan(): List<RomEntry> = RomScanner.collect(listOf(root)).mapNotNull(RomResolver::resolve)

    @Test
    fun extractedTitleIsItsRpxNamedAfterTheFolder() {
        file("wiiu/젤다의 전설 야생의 숨결/code/U-King.rpx")
        file("wiiu/젤다의 전설 야생의 숨결/code/app.xml")
        file("wiiu/젤다의 전설 야생의 숨결/meta/meta.xml", "<menu/>")
        file("wiiu/젤다의 전설 야생의 숨결/content/Model/a.bin")
        file("wiiu/젤다의 전설 야생의 숨결/content/Other.rpx")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.WIIU, games[0].system)
        assertEquals("U-King.rpx", games[0].file.name)
        assertEquals("젤다의 전설 야생의 숨결", games[0].title)
        assertEquals(File(root, "wiiu"), FolderGames.container(games[0]))
    }

    @Test
    fun boxartFolderBesideTheTitleFolderIsUsed() {
        file("wiiu/Mario Kart 8/code/Turbo.rpx")
        file("wiiu/Mario Kart 8/meta/meta.xml", "<menu/>")
        val art = file("wiiu/boxart/Mario Kart 8.png")

        assertEquals(art, LocalBoxart.find(scan().single()))
    }

    @Test
    fun imageFilesAreGamesByExtension() {
        file("roms/Splatoon.wua")
        file("roms/Pikmin 3.wux")
        file("roms/Kirby.wud")

        val games = scan().sortedBy { it.file.name }

        assertEquals(listOf("Kirby", "Pikmin 3", "Splatoon"), games.map { it.title })
        games.forEach { assertEquals(GameSystem.WIIU, it.system) }
    }

    @Test
    fun metaPrefersHangulThenEnglish() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <menu type="complex" access="777">
              <title_id type="hexBinary" length="8">00050000101c9500</title_id>
              <longname_ja type="string" length="512">ゼルダの伝説
            ブレス オブ ザ ワイルド</longname_ja>
              <longname_en type="string" length="512">The Legend of Zelda
            Breath of the Wild</longname_en>
              <longname_ko type="string" length="512">젤다의 전설
            브레스 오브 더 와일드</longname_ko>
            </menu>
        """.trimIndent()

        val (titleId, title) = WiiUMeta.parse(xml)

        assertEquals("00050000101C9500", titleId)
        assertEquals("젤다의 전설 브레스 오브 더 와일드", title)
    }

    @Test
    fun metaWithEnglishInKoreanSlotFallsBackToEnglish() {
        val xml = "<menu><longname_ko>Mario Kart 8</longname_ko><longname_en>Mario Kart 8 &amp; More</longname_en></menu>"

        assertEquals("Mario Kart 8 & More", WiiUMeta.parse(xml).second)
        assertNull(WiiUMeta.parse(xml).first)
    }

    @Test
    fun readFindsMetaBesideCode() {
        val rpx = file("t/code/a.rpx")
        file("t/meta/meta.xml", "<menu><title_id>0005000010101C00</title_id><product_code>WUP-P-ALZP</product_code><longname_en>Game</longname_en></menu>")
        file("t/meta/iconTex.tga")

        val info = WiiUMeta.read(rpx)

        assertNotNull(info)
        assertEquals("0005000010101C00", info!!.titleId)
        assertEquals("ALZP", info.productCode)
        assertEquals("Game", info.title)
        assertEquals("iconTex.tga", info.iconFile?.name)
        assertNull(WiiUMeta.read(file("loose/b.rpx")))
    }

    @Test
    fun tgaBottomUpAndRleDecode() {
        // 2x2, 32 bits, bottom row first: blue red / green white (bottom), so the top row is green white.
        val header = byteArrayOf(0, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 2, 0, 32, 8)
        val bgra = byteArrayOf(
            -1, 0, 0, -1, 0, 0, -1, -1,
            0, -1, 0, -1, -1, -1, -1, -1,
        )
        val (width, height, pixels) = WiiUMeta.decodeTga(header + bgra)!!
        assertEquals(2, width)
        assertEquals(2, height)
        assertArrayEquals(intArrayOf(0xFF00FF00.toInt(), -1, 0xFF0000FF.toInt(), 0xFFFF0000.toInt()), pixels)

        val rleHeader = byteArrayOf(0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2, 0, 2, 0, 24, 0x20)
        val rle = byteArrayOf(0x83.toByte(), 0, 0, -1)
        assertArrayEquals(IntArray(4) { 0xFFFF0000.toInt() }, WiiUMeta.decodeTga(rleHeader + rle)!!.third)
    }

    @Test
    fun keyListsAreTheWiiUKeyFile() {
        for (name in listOf("keys.txt", "Wii U Keys.txt", "wiiu_keys.txt")) {
            assertEquals("Cemu/keys.txt", BiosCatalog.match(name, "")?.path)
        }
        assertNull(BiosCatalog.match("readme.txt", ""))
        assertEquals(listOf("Cemu/keys.txt"), BiosCatalog.filesFor(GameSystem.WIIU).map { it.path })
    }

    @Test
    fun discProductCodeFromWudAndWux() {
        val header = "WUP-P-ARKP-0-00".toByteArray(Charsets.US_ASCII)
        val wud = File(root, "Game.wud").apply { writeBytes(header + ByteArray(0x8000)) }
        assertEquals("ARKP", WiiUDisc.productCode(wud))

        // WUX: 32-byte header, 3 sectors of 0x100 in the index table (sector 0 stored second), data from 0x100.
        val sectorSize = 0x100
        val out = java.io.ByteArrayOutputStream()
        val head = java.nio.ByteBuffer.allocate(32).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        head.putInt(0x30585557).putInt(0x1099D02E).putInt(sectorSize).putInt(0).putLong(3L * sectorSize).putInt(0).putInt(0)
        out.write(head.array())
        val index = java.nio.ByteBuffer.allocate(12).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(1).putInt(0).putInt(0)
        out.write(index.array())
        out.write(ByteArray(sectorSize - 44))
        out.write(ByteArray(sectorSize))
        out.write(header + ByteArray(sectorSize - header.size))
        val wux = File(root, "Game.wux").apply { writeBytes(out.toByteArray()) }
        assertEquals("ARKP", WiiUDisc.productCode(wux))
        assertNull(WiiUDisc.productCode(file("Bad.wud", "nothing here at all, really")))
    }
}
