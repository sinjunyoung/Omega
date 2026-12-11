package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.ArcadeKind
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
    }

    @After
    fun tearDown() {
        RomClassifier.arcade = null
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
}
