package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FolderGamesTest {
    private lateinit var root: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("omega-folder-games").toFile()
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

    private fun zip(path: String, charset: Charset, vararg entries: String): File {
        val target = File(root, path).apply { parentFile?.mkdirs() }
        ZipOutputStream(target.outputStream(), charset).use { out ->
            entries.forEach {
                out.putNextEntry(ZipEntry(it))
                out.write(1)
                out.closeEntry()
            }
        }
        return target
    }

    private fun scan(): List<RomEntry> = RomScanner.collect(listOf(root)).mapNotNull(RomResolver::resolve)

    @Test
    fun easyRpgFolderIsOneGameNamedAfterTheFolder() {
        file("easyrpg/그림의 공터/RPG_RT.ldb")
        file("easyrpg/그림의 공터/RPG_RT.lmt")
        file("easyrpg/그림의 공터/Music/theme.wav")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.EASYRPG, games[0].system)
        assertEquals("그림의 공터", games[0].title)
        assertEquals(games[0].file, FolderGames.launchPath(games[0]))
    }

    @Test
    fun easyRpgZipAtRootLaunchesTheZip() {
        val archive = zip("easyrpg/던전 원더러.zip", Charset.forName("MS949"), "RPG_RT.ldb", "Battle/2003검.png")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.EASYRPG, games[0].system)
        assertEquals("던전 원더러", games[0].title)
        assertEquals(archive, FolderGames.launchPath(games[0]))
    }

    @Test
    fun easyRpgZipWithOneFolderLaunchesInsideIt() {
        val archive = zip("easyrpg/달.zip", Charset.forName("MS949"), "달의 이야기/RPG_RT.ldb", "달의 이야기/Title/t.png")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals("${archive.path}#달의 이야기/RPG_RT.ldb", FolderGames.launchPath(games[0]).path)
    }

    @Test
    fun pc98CommandFolderIsOneGame() {
        file("PC98/노부나가/Nobunaga.cmd", "np2kai \"Nobunaga.hdi\" \"Boot.hdm\"")
        file("PC98/노부나가/Nobunaga.hdi")
        file("PC98/노부나가/Boot.hdm")
        file("PC98/노부나가/np2kai/font.bmp")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.PC98, games[0].system)
        assertEquals("Nobunaga.cmd", games[0].file.name)
        assertEquals("노부나가", games[0].title)
    }

    @Test
    fun pc98FolderWithoutCommandPrefersTheHardDisk() {
        file("PC98/7 영웅 이야기/Boot.fdi")
        file("PC98/7 영웅 이야기/7 영웅 이야기.hdi")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals("7 영웅 이야기.hdi", games[0].file.name)
        assertEquals("7 영웅 이야기", games[0].title)
    }

    @Test
    fun pc98DisksLooseInTheSystemFolderAreSeparateGames() {
        file("PC98/Ys.hdi")
        file("PC98/Sorcerian.fdi")

        val games = scan().sortedBy { it.title }

        assertEquals(listOf("Sorcerian", "Ys"), games.map { it.title })
    }

    @Test
    fun otherCmdFilesAreIgnored() {
        file("PC98/Game/run.cmd", "@echo off")

        assertTrue(scan().isEmpty())
    }

    @Test
    fun boxartFolderIsMatchedByTitle() {
        file("easyrpg/그림의 공터/RPG_RT.ldb")
        val art = file("easyrpg/boxart/그림의 공터.jpg")
        file("snes/Mario.sfc")

        val games = scan().associateBy { it.system }

        assertEquals(art, LocalBoxart.find(games.getValue(GameSystem.EASYRPG)))
        assertTrue(LocalBoxart.hasFolder(games.getValue(GameSystem.EASYRPG)))
        assertNull(LocalBoxart.find(games.getValue(GameSystem.SNES)))
        assertFalse(LocalBoxart.hasFolder(games.getValue(GameSystem.SNES)))
    }

    @Test
    fun rgssFolderLaunchesGameIni() {
        file("mkxp/포켓몬/Game.ini", "[Game]")
        file("mkxp/포켓몬/Game.rgssad")
        file("mkxp/포켓몬/Audio/BGM/숲.ogg")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.RGSS, games[0].system)
        assertEquals("Game.ini", games[0].file.name)
        assertEquals("포켓몬", games[0].title)
        assertEquals(games[0].file, FolderGames.launchPath(games[0]))
    }

    @Test
    fun rgssFolderWithScriptsOnlyIsDetected() {
        file("mkxp/Another Red/Game.ini", "[Game]")
        file("mkxp/Another Red/Data/Scripts.rxdata")

        val games = scan()

        assertEquals(listOf(GameSystem.RGSS), games.map { it.system })
    }

    @Test
    fun rgssZipLaunchesTheZip() {
        val archive = zip("mkxp/PokemonAnotherRed.zip", Charsets.UTF_8, "Game.ini", "Data/Scripts.rxdata", "Audio/BGM/숲을 따라서.ogg")

        val games = scan()

        assertEquals(1, games.size)
        assertEquals(GameSystem.RGSS, games[0].system)
        assertEquals("PokemonAnotherRed", games[0].title)
        assertEquals(archive, FolderGames.launchPath(games[0]))
    }

    @Test
    fun gameIniWithoutRgssDataIsIgnored() {
        file("pc/Something/Game.ini", "[Game]")

        assertTrue(scan().isEmpty())
    }

    @Test
    fun rgssZipWithDuplicateEntryNamesIsStillFound() {
        val target = zip("mkxp/Duplicate.zip", Charsets.UTF_8, "Game.ini", "Data/Scripts.rxdata", "Audio/a.ogg", "Audio/b.ogg")
        val bytes = target.readBytes()
        val from = "Audio/b.ogg".toByteArray()
        val to = "Audio/a.ogg".toByteArray()
        var index = 0
        while (index <= bytes.size - from.size) {
            if ((from.indices).all { bytes[index + it] == from[it] }) {
                to.copyInto(bytes, index)
            }
            index++
        }
        target.writeBytes(bytes)

        assertEquals(4, ZipNames.read(target).size)
        assertEquals(2, ZipNames.read(target).count { it == "Audio/a.ogg" })
        assertEquals(GameSystem.RGSS, RomResolver.resolve(target)?.system)
    }

    private fun bytes(path: String, content: ByteArray): File =
        File(root, path).apply {
            parentFile?.mkdirs()
            writeBytes(content)
        }

    private fun zipWith(path: String, charset: Charset, entries: Map<String, ByteArray>): File {
        val target = File(root, path).apply { parentFile?.mkdirs() }
        ZipOutputStream(target.outputStream(), charset).use { out ->
            entries.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content)
                out.closeEntry()
            }
        }
        return target
    }

    @Test
    fun easyRpgFolderTitleComesFromRpgRtIni() {
        val cp949 = Charset.forName("MS949")
        file("easyrpg/folder name/RPG_RT.ldb")
        bytes("easyrpg/folder name/RPG_RT.ini", "[RPG_RT]\r\nGameTitle=그림의 공터\r\nMapEditMode=1\r\n".toByteArray(cp949))

        val game = scan().single()

        assertEquals("그림의 공터", FolderGames.embeddedTitle(game))
        assertEquals("folder name", game.title)
    }

    @Test
    fun easyRpgZipTitleComesFromIniNextToTheDatabase() {
        val cp949 = Charset.forName("MS949")
        val archive = zipWith(
            "easyrpg/달.zip",
            cp949,
            mapOf(
                "달의 이야기/RPG_RT.ldb" to byteArrayOf(1),
                "달의 이야기/RPG_RT.ini" to "[RPG_RT]\r\nGameTitle=달의 이야기 한글판\r\n".toByteArray(cp949),
            ),
        )

        val game = RomResolver.resolve(archive)!!

        assertEquals("달의 이야기 한글판", FolderGames.embeddedTitle(game))
    }

    @Test
    fun rgssTitleComesFromGameIni() {
        file("mkxp/Another/Game.ini", "\uFEFF[Game]\r\nLibrary=System\\RGSS301.dll\r\nTitle=포켓몬스터 어나더 레드\r\n")
        file("mkxp/Another/Game.rgss3a")
        val archive = zipWith(
            "mkxp/Japanese.zip",
            Charsets.UTF_8,
            mapOf(
                "Game.ini" to "[Game]\r\nTitle=ドラゴン\r\n".toByteArray(Charset.forName("windows-31j")),
                "Game.rgss2a" to byteArrayOf(1),
            ),
        )

        val folder = scan().single { it.file.extension.equals("ini", ignoreCase = true) }

        assertEquals("포켓몬스터 어나더 레드", FolderGames.embeddedTitle(folder))
        assertEquals("ドラゴン", FolderGames.embeddedTitle(RomResolver.resolve(archive)!!))
    }

    @Test
    fun missingTitleFallsBackToTheFolderName() {
        file("easyrpg/폴더 이름/RPG_RT.ldb")
        file("easyrpg/폴더 이름/RPG_RT.ini", "[RPG_RT]\r\nGameTitle=\r\n")

        val game = scan().single()

        assertNull(FolderGames.embeddedTitle(game))
        assertEquals("폴더 이름", game.copy(identification = com.sinjunyoung.omega.gamedb.Identification()).displayTitle)
    }
}
