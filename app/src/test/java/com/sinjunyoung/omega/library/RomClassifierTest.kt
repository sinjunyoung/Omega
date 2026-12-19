package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.ArcadeKind
import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.NintendoDisc
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomClassifierTest {
    private lateinit var directory: File

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("omega-classifier").toFile()
        RomClassifier.arcade = { name ->
            when (name) {
                "sf2", "kof98" -> ArcadeKind.GAME
                "neogeo" -> ArcadeKind.BIOS
                else -> null
            }
        }
        RomClassifier.romset = { name -> if (name == "mvsc2") GameSystem.NAOMI else null }
    }

    @After
    fun tearDown() {
        RomClassifier.arcade = null
        RomClassifier.romset = null
        directory.deleteRecursively()
    }

    private fun zip(name: String, entry: String): File {
        val file = File(directory, name)
        ZipOutputStream(file.outputStream()).use { output ->
            output.putNextEntry(ZipEntry(entry))
            output.write(ByteArray(16))
            output.closeEntry()
        }
        return file
    }

    @Test
    fun classifiesArcadeRomsetsByName() {
        val result = RomClassifier.classify(zip("sf2.zip", "sf2_09.bin"))
        assertEquals(GameSystem.ARCADE, result?.system)
        assertNull(result?.archiveEntry)
    }

    @Test
    fun skipsArcadeBios() {
        assertNull(RomClassifier.classify(zip("neogeo.zip", "sp-s2.sp1")))
    }

    @Test
    fun keepsCartridgeZips() {
        val result = RomClassifier.classify(zip("Super Mario World.zip", "Super Mario World.sfc"))
        assertEquals(GameSystem.SNES, result?.system)
        assertEquals("Super Mario World.sfc", result?.archiveEntry)
    }

    @Test
    fun treatsArcadeSevenZipOnlyWhenKnown() {
        val known = File(directory, "kof98.7z").apply { writeBytes(ByteArray(8)) }
        val unknown = File(directory, "random.7z").apply { writeBytes(ByteArray(8)) }
        assertEquals(GameSystem.ARCADE, RomClassifier.classify(known)?.system)
        assertNull(RomClassifier.classify(unknown))
    }

    private fun image(name: String, size: Int, block: (ByteArray) -> Unit): File =
        File(directory, name).apply { writeBytes(ByteArray(size).also(block)) }

    private fun ByteArray.put(offset: Int, text: String) = text.toByteArray(Charsets.ISO_8859_1).copyInto(this, offset)

    private fun ByteArray.putBe(offset: Int, value: Long) {
        for (i in 0 until 4) this[offset + i] = (value shr (24 - i * 8)).toByte()
    }

    @Test
    fun classifiesNaomiRomsetsByName() {
        val result = RomClassifier.classify(zip("mvsc2.zip", "mpr-23048.ic17s"))
        assertEquals(GameSystem.NAOMI, result?.system)
        assertNull(result?.archiveEntry)
    }

    @Test
    fun classifiesSegaDiscImages() {
        val saturn = image("saturn.iso", 2048 * 20) { it.put(0, "SEGA SEGASATURN "); it.put(0x20, "T-6802G   ") }
        val segaCd = image("segacd.iso", 2048 * 20) { it.put(0, "SEGADISCSYSTEM  "); it.put(0x180, "GM T-93175 -00") }
        val dreamcast = image("dreamcast.iso", 2048 * 20) { it.put(0, "SEGA SEGAKATANA "); it.put(0x40, "HDR-0001  ") }
        assertEquals(GameSystem.SATURN, RomClassifier.classify(saturn)?.system)
        assertEquals(GameSystem.SEGACD, RomClassifier.classify(segaCd)?.system)
        assertEquals(GameSystem.DC, RomClassifier.classify(dreamcast)?.system)
        assertEquals("T6802G", DiscProbe.probe(saturn)?.serial)
        assertEquals("T93175", DiscProbe.probe(segaCd)?.serial)
        assertEquals("HDR0001", DiscProbe.probe(dreamcast)?.serial)
    }

    @Test
    fun classifiesNintendoDiscImages() {
        val gameCube = image("gamecube.iso", 2048 * 20) { it.put(0, "GW7P01"); it.putBe(0x1C, 0xC2339F3DL) }
        val wii = image("wii.iso", 2048 * 20) { it.put(0, "RSPE01"); it.putBe(0x18, 0x5D1C9EA3L) }
        val rvz = image("wii.rvz", 0x100) { it.put(0, "RVZ\u0001"); it.put(0x58, "RSPE01"); it.putBe(0x58 + 0x18, 0x5D1C9EA3L) }
        val wbfs = image("wii.wbfs", 0x400) { it.put(0, "WBFS"); it[8] = 9; it.put(0x200, "RSPE01"); it.putBe(0x200 + 0x18, 0x5D1C9EA3L) }
        assertEquals(GameSystem.GC, RomClassifier.classify(gameCube)?.system)
        assertEquals(GameSystem.WII, RomClassifier.classify(wii)?.system)
        assertEquals(GameSystem.WII, RomClassifier.classify(rvz)?.system)
        assertEquals(GameSystem.WII, RomClassifier.classify(wbfs)?.system)
        assertEquals("GW7P", NintendoDisc.probe(gameCube)?.serial)
        assertEquals("RSPE", NintendoDisc.probe(rvz)?.serial)
    }

    @Test
    fun usesPlatformFolderWhenContentIsUnknown() {
        val naomi = File(directory, "NAOMI").apply { mkdirs() }
        val dreamcast = File(directory, "Dreamcast").apply { mkdirs() }
        val game = zip("NAOMI/unknownset.zip", "rom.ic22")
        val bios = zip("NAOMI/naomi.zip", "epr-21576.ic27")
        val disc = File(dreamcast, "Game (Japan).m3u").apply { writeText("missing.chd\n") }
        val track = File(dreamcast, "Game (Japan) (Track 1).bin").apply { writeBytes(ByteArray(2352)) }
        assertEquals(GameSystem.NAOMI, RomClassifier.classify(game)?.system)
        assertNull(RomClassifier.classify(bios))
        assertEquals(GameSystem.DC, RomClassifier.classify(disc)?.system)
        assertNull(RomClassifier.classify(track))
        assertEquals(naomi, game.parentFile)
    }

    private fun msxRom(name: String, idOffset: Int?, size: Int = 0x8000): File =
        image(name, size) { bytes -> idOffset?.let { bytes.put(it, "AB") } }

    @Test
    fun classifiesMsxCartridgesByTheirId() {
        assertEquals(GameSystem.MSX, RomClassifier.classify(msxRom("Penguin Adventure.rom", 0))?.system)
        assertEquals(GameSystem.MSX, RomClassifier.classify(msxRom("Basic Game.mx1", 0x4000))?.system)
        assertNull(RomClassifier.classify(msxRom("scph70012.rom", null)))
    }

    @Test
    fun classifiesMsxDisksTapesAndZippedCartridges() {
        assertEquals(GameSystem.MSX, RomClassifier.classify(File(directory, "Disk Game.dsk").apply { writeBytes(ByteArray(737_280)) })?.system)
        assertEquals(GameSystem.MSX, RomClassifier.classify(File(directory, "Tape Game.cas").apply { writeBytes(ByteArray(64)) })?.system)

        val zipped = File(directory, "Aleste.zip")
        ZipOutputStream(zipped.outputStream()).use { output ->
            output.putNextEntry(ZipEntry("Aleste.rom"))
            output.write(ByteArray(0x4000).also { it.put(0, "AB") })
            output.closeEntry()
        }
        val result = RomClassifier.classify(zipped)
        assertEquals(GameSystem.MSX, result?.system)
        assertEquals("Aleste.rom", result?.archiveEntry)
        assertNull(RomClassifier.classify(zip("chips.zip", "ic12.rom")))
    }

    @Test
    fun classifiesMsxDiskPlaylists() {
        File(directory, "Snatcher (Disk 1).dsk").writeBytes(ByteArray(16))
        val playlist = File(directory, "Snatcher.m3u").apply { writeText("Snatcher (Disk 1).dsk\nSnatcher (Disk 2).dsk\n") }
        assertEquals(GameSystem.MSX, RomClassifier.classify(playlist)?.system)
    }

    @Test
    fun classifiesWonderSwanByExtension() {
        assertEquals(GameSystem.WS, RomClassifier.classify(image("Super Robot Taisen Compact.ws", 0x10000) {})?.system)
        assertEquals(GameSystem.WSC, RomClassifier.classify(image("Final Fantasy.wsc", 0x10000) {})?.system)
        val result = RomClassifier.classify(zip("Super Robot Taisen Compact 3.zip", "Super Robot Taisen Compact 3.wsc"))
        assertEquals(GameSystem.WSC, result?.system)
        assertEquals("Super Robot Taisen Compact 3.wsc", result?.archiveEntry)
    }

    @Test
    fun classifiesNeoGeoPocketByExtension() {
        assertEquals(GameSystem.NGP, RomClassifier.classify(image("King of Fighters R-1.ngp", 0x10000) {})?.system)
        assertEquals(GameSystem.NGPC, RomClassifier.classify(image("SNK vs. Capcom - Card Fighters Clash.ngc", 0x10000) {})?.system)
        assertEquals(GameSystem.NGPC, RomClassifier.classify(image("Metal Slug 2nd Mission.ngpc", 0x10000) {})?.system)
        val result = RomClassifier.classify(zip("Sonic the Hedgehog - Pocket Adventure.zip", "Sonic the Hedgehog - Pocket Adventure.ngc"))
        assertEquals(GameSystem.NGPC, result?.system)
        assertEquals("Sonic the Hedgehog - Pocket Adventure.ngc", result?.archiveEntry)
    }

    // Korean patches of color games are often named .ngp; the header's color flag decides, as it does for the cores.
    @Test
    fun classifiesNeoGeoPocketByTheColorFlag() {
        fun header(color: Boolean): (ByteArray) -> Unit = { data ->
            "COPYRIGHT BY SNK CORPORATION".toByteArray(Charsets.ISO_8859_1).copyInto(data)
            data[0x23] = if (color) 0x10 else 0x00
        }
        assertEquals(GameSystem.NGPC, RomClassifier.classify(image("KOFR-2.NGP", 0x10000, header(true)))?.system)
        assertEquals(GameSystem.NGP, RomClassifier.classify(image("KOFR-1.NGP", 0x10000, header(false)))?.system)
        assertEquals(GameSystem.NGP, RomClassifier.classify(image("Neo Cherry Master.ngc", 0x10000, header(false)))?.system)
    }

    @Test
    fun classifiesPcEngineByExtension() {
        assertEquals(GameSystem.PCE, RomClassifier.classify(image("Tengai Makyou II.pce", 0x10000) {})?.system)
        val result = RomClassifier.classify(zip("R-Type.zip", "R-Type.pce"))
        assertEquals(GameSystem.PCE, result?.system)
        assertEquals("R-Type.pce", result?.archiveEntry)
    }

    /** Raw 2352-byte sectors: audio is silence, a data sector has the sync pattern, Mode 1 and [user] at 16. */
    private fun rawSectors(count: Int, data: Boolean, user: (Int, ByteArray) -> Unit = { _, _ -> }): ByteArray {
        val bytes = ByteArray(count * 2352)
        if (data) {
            for (sector in 0 until count) {
                val base = sector * 2352
                for (i in 1..10) bytes[base + i] = -1
                bytes[base + 15] = 1
                ByteArray(2048).also { user(sector, it) }.copyInto(bytes, base + 16)
            }
        }
        return bytes
    }

    private fun pcEngineData(sector: Int, user: ByteArray) {
        if (sector == 0) user.put(0x264, "NEC Home Electoronics")
        if (sector == 1) user.put(0x20, "PC Engine CD-ROM SYSTEM")
    }

    // A PC Engine CD starts with an audio track; its data track (track 2) is in its own file or after the audio in one file.
    @Test
    fun classifiesPcEngineCdByItsDataTrack() {
        File(directory, "Ys (Track 01).bin").writeBytes(rawSectors(300, false))
        File(directory, "Ys (Track 02).bin").writeBytes(rawSectors(4, true, ::pcEngineData))
        val split = File(directory, "Ys.cue").apply {
            writeText(
                "FILE \"Ys (Track 01).bin\" BINARY\n  TRACK 01 AUDIO\n    INDEX 01 00:00:00\n" +
                    "FILE \"Ys (Track 02).bin\" BINARY\n  TRACK 02 MODE1/2352\n    INDEX 01 00:00:00\n",
            )
        }
        File(directory, "Gate.bin").writeBytes(rawSectors(450, false) + rawSectors(4, true, ::pcEngineData))
        val single = File(directory, "Gate.cue").apply {
            writeText("FILE \"Gate.bin\" BINARY\n  TRACK 01 AUDIO\n    INDEX 01 00:00:00\n  TRACK 02 MODE1/2352\n    INDEX 00 00:04:00\n    INDEX 01 00:06:00\n")
        }
        File(directory, "Dracula.img").writeBytes(rawSectors(300, false) + rawSectors(4, true, ::pcEngineData))
        val cloneCd = File(directory, "Dracula.ccd").apply { writeText("[TRACK 1]\nMODE=0\nINDEX 1=0\n[TRACK 2]\nMODE=1\nINDEX 1=300\n") }
        assertEquals(GameSystem.PCECD, RomClassifier.classify(split)?.system)
        assertEquals(GameSystem.PCECD, RomClassifier.classify(single)?.system)
        assertEquals(GameSystem.PCECD, RomClassifier.classify(cloneCd)?.system)
    }

    @Test
    fun classifiesUnmarkedPcEngineCdsByFolder() {
        val folder = File(directory, "pcecd").apply { mkdirs() }
        File(folder, "Games Express.bin").writeBytes(rawSectors(4, true))
        val cue = File(folder, "Games Express.cue").apply { writeText("FILE \"Games Express.bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n") }
        assertEquals(GameSystem.PCECD, RomClassifier.classify(cue)?.system)
    }

    @Test
    fun classifiesMasterSystemByExtension() {
        assertEquals(GameSystem.SMS, RomClassifier.classify(image("Alex Kidd in Miracle World.sms", 0x20000) {})?.system)
        assertEquals(GameSystem.SMS, RomClassifier.classify(zip("Wonder Boy III.zip", "Wonder Boy III.sms"))?.system)
        assertEquals(GameSystem.GG, RomClassifier.classify(image("Shinobi II.gg", 0x40000) {})?.system)
    }
}
