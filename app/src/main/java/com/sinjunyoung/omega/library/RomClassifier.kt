package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.ArcadeKind
import com.sinjunyoung.omega.probe.CartridgeHeaders
import com.sinjunyoung.omega.probe.DiscInfo
import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.FileSource
import com.sinjunyoung.omega.probe.MsxRom
import com.sinjunyoung.omega.probe.NeoGeoPocketRom
import com.sinjunyoung.omega.probe.NintendoDisc
import com.sinjunyoung.omega.probe.Ps3
import com.sinjunyoung.omega.probe.VitaContent
import com.sinjunyoung.omega.probe.WiiUDisc
import com.sinjunyoung.omega.probe.WiiUNus
import com.sinjunyoung.omega.probe.Xbox360
import com.sinjunyoung.omega.probe.ZipEntrySource
import java.io.File
import java.util.zip.ZipFile

object RomClassifier {
    private val discExtensions = setOf("cue", "iso", "pbp", "m3u", "chd", "ccd", "mds", "toc")
    private val cartridgeExtensions = GameSystem.entries.flatMap { it.extensions }.toSet()

    private val arcadeExtensions = setOf("zip", "7z")

    val candidateExtensions: Set<String> = cartridgeExtensions + discExtensions + arcadeExtensions + NintendoDisc.extensions + FolderGames.pc98Disks + setOf("bin", "pkg")

    @Volatile
    var arcade: ((String) -> ArcadeKind?)? = null

    @Volatile
    var romset: ((String) -> GameSystem?)? = null

    data class Result(val system: GameSystem, val archiveEntry: String?)

    fun isCandidate(file: File): Boolean = file.extension.lowercase() in candidateExtensions || Xbox360.isPackagePath(file)

    fun classify(file: File): Result? = classifyFolderGame(file) ?: classifyByContent(file) ?: classifyByFolder(file)

    private fun classifyFolderGame(file: File): Result? = when {
        FolderGames.isEasyRpgDatabase(file) -> Result(GameSystem.EASYRPG, null)
        FolderGames.isRgssIni(file) -> Result(GameSystem.RGSS, null)
        FolderGames.isPc98(file) -> Result(GameSystem.PC98, null)
        VitaContent.isEboot(file) -> Result(GameSystem.VITA, null)
        WiiUNus.isTitleTmd(file) -> Result(GameSystem.WIIU, null)
        Xbox360.isDefaultXex(file) -> if (Xbox360.xexTitleId(file) != null) Result(GameSystem.XBOX360, null) else null
        Xbox360.isPackagePath(file) -> if (Xbox360.readPackage(file) != null) Result(GameSystem.XBOX360, null) else null
        else -> null
    }

    private fun classifyByFolder(file: File): Result? {
        val extension = file.extension.lowercase()
        val system = folderSystem(file) ?: return null
        val accepted = when (system) {
            GameSystem.NAOMI, GameSystem.NAOMI2 -> if (file.nameWithoutExtension.lowercase() in NAOMI_BIOS) emptySet() else arcadeExtensions
            GameSystem.SEGACD, GameSystem.SATURN -> setOf("cue", "chd", "iso", "m3u")
            // A disc ares does not tell from its data (the Games Express discs, no NEC credits) is a PC Engine CD by its folder.
            GameSystem.PCECD -> setOf("cue", "chd", "ccd", "toc", "m3u")
            GameSystem.DC -> setOf("cue", "chd", "m3u")
            GameSystem.GC, GameSystem.WII -> NintendoDisc.extensions
            else -> emptySet()
        }
        return if (extension in accepted) Result(system, null) else null
    }

    private fun folderSystem(file: File): GameSystem? =
        generateSequence(file.parentFile) { it.parentFile }
            .take(2)
            .firstNotNullOfOrNull { FOLDER_SYSTEMS[it.name.lowercase().filter { ch -> ch.isLetterOrDigit() }] }

    private val FOLDER_SYSTEMS = mapOf(
        "naomi" to GameSystem.NAOMI,
        "naomi2" to GameSystem.NAOMI2,
        "dc" to GameSystem.DC,
        "dreamcast" to GameSystem.DC,
        "segadreamcast" to GameSystem.DC,
        "ss" to GameSystem.SATURN,
        "saturn" to GameSystem.SATURN,
        "segasaturn" to GameSystem.SATURN,
        "mcd" to GameSystem.SEGACD,
        "megacd" to GameSystem.SEGACD,
        "segacd" to GameSystem.SEGACD,
        "pcecd" to GameSystem.PCECD,
        "pcenginecd" to GameSystem.PCECD,
        "tgcd" to GameSystem.PCECD,
        "tg16cd" to GameSystem.PCECD,
        "turbografxcd" to GameSystem.PCECD,
        "gc" to GameSystem.GC,
        "ngc" to GameSystem.GC,
        "gamecube" to GameSystem.GC,
        "wii" to GameSystem.WII,
    )

    private val NAOMI_BIOS = setOf("naomi", "naomi2", "naomigd", "awbios", "f355bios", "f355dlx", "airlbios", "hod2bios")

    private fun classifyByContent(file: File): Result? = try {
        val extension = file.extension.lowercase()
        val arcadeKind = if (extension in arcadeExtensions) arcade?.invoke(file.nameWithoutExtension) else null
        val romsetSystem = if (extension in arcadeExtensions && arcadeKind == null) romset?.invoke(file.nameWithoutExtension) else null
        when {
            arcadeKind == ArcadeKind.BIOS -> null
            arcadeKind == ArcadeKind.GAME -> Result(GameSystem.ARCADE, null)
            romsetSystem != null -> Result(romsetSystem, null)
            extension == "7z" -> null
            extension == "zip" -> FolderGames.archiveGame(file)?.let { Result(it.system, it.entry) } ?: vita(file) ?: zip(file)
            extension == "vpk" -> vita(file)
            // A Vita game's PKG, or a PS3 game's (Ps3.isGamePkg: its PARAM.SFO says HG); updates and DLC are not listed
            extension == "pkg" -> when {
                VitaContent.isGamePkg(file) -> Result(GameSystem.VITA, null)
                Ps3.isGamePkg(file) -> Result(GameSystem.PS3, null)
                else -> null
            }
            extension == "bin" -> if (genesisFile(file)) Result(GameSystem.GENESIS, null) else null
            extension == "iso" -> (DiscProbe.probe(file) ?: NintendoDisc.probe(file))?.let { Result(it.system, null) }
                ?: Result(GameSystem.WIIU, null).takeIf { WiiUDisc.productCode(file) != null }
            extension == "cso" -> Result(DiscProbe.probe(file)?.system ?: GameSystem.PSP, null)
            extension == "m3u" && isMsxPlaylist(file) -> Result(GameSystem.MSX, null)
            extension in MsxRom.cartridgeExtensions -> if (FileSource(file).use(MsxRom::isCartridge)) Result(GameSystem.MSX, null) else null
            extension in NeoGeoPocketRom.extensions -> (FileSource(file).use(NeoGeoPocketRom::system) ?: GameSystem.fromExtension(extension))?.let { Result(it, null) }
            extension in discExtensions -> (DiscProbe.probe(file) ?: nintendoPlaylist(file))?.let { Result(it.system, null) }?.takeIf { runnable(it.system, file) }
            extension in NintendoDisc.extensions -> NintendoDisc.probe(file)?.let { Result(it.system, null) }
            else -> GameSystem.fromExtension(extension)?.let { Result(it, null) }
        }
    } catch (e: Exception) {
        ScanLog.failed("classify", file, e)
        null
    }

    private fun vita(file: File): Result? = if (VitaContent.isArchiveGame(ZipNames.read(file))) Result(GameSystem.VITA, null) else null

    private fun zip(file: File): Result? = zipEntries(file)
        .filter { !it.isDirectory }
        .mapNotNull { entry ->
            val extension = entry.name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
            when {
                extension == "bin" -> entry.name.takeIf { genesisEntry(file, it) }?.let { Result(GameSystem.GENESIS, it) }
                extension in MsxRom.cartridgeExtensions ->
                    entry.name.takeIf { ZipEntrySource(file, it).use(MsxRom::isCartridge) }?.let { Result(GameSystem.MSX, it) }
                extension in NeoGeoPocketRom.extensions ->
                    (ZipEntrySource(file, entry.name).use(NeoGeoPocketRom::system) ?: GameSystem.fromExtension(extension))?.let { Result(it, entry.name) }
                else -> GameSystem.fromExtension(extension)?.takeIf { it !in DISC_SYSTEMS }?.let { Result(it, entry.name) }
            }
        }
        .firstOrNull()

    /** Entry names as ZipFile gives them; a zip on a share is read through [ZipNames], ZipFile needs a local path. */
    private fun zipEntries(file: File): Sequence<ZipNames.Item> =
        if (RomFiles.isNetwork(file)) {
            ZipNames.items(file).asSequence()
        } else {
            ZipFile(file).use { zip -> zip.entries().asSequence().map { ZipNames.Item(it.name, it.size) }.toList() }.asSequence()
        }

    private val DISC_SYSTEMS = setOf(GameSystem.PSP, GameSystem.N3DS, GameSystem.DC, GameSystem.GC, GameSystem.WII, GameSystem.WIIU, GameSystem.XBOX360, GameSystem.PS3)

    // Multi-disk MSX games list their .dsk (or .cas) files in an m3u, like discs of the CD systems.
    private fun isMsxPlaylist(file: File): Boolean =
        DiscProbe.firstDisc(file)?.extension?.lowercase()?.let { it in MsxRom.mediaExtensions } == true

    // A GameCube or Wii game on two discs lists them in an m3u like the CD systems; DiscProbe does not read Nintendo discs.
    /** A disc in a description no core of its system opens (a Mega-CD game as .ccd) is left out, and the log says why. */
    private fun runnable(system: GameSystem, file: File): Boolean =
        CoreRegistry.coresFor(system).any { it.supports(file.extension) }.also { if (!it) ScanLog.unsupported(file, system) }

    private fun nintendoPlaylist(file: File): DiscInfo? =
        if (file.extension.equals("m3u", ignoreCase = true)) {
            DiscProbe.firstDisc(file)?.takeIf { it.extension.lowercase() in NintendoDisc.extensions }?.let(NintendoDisc::probe)
        } else {
            null
        }

    private fun genesisFile(file: File): Boolean = RomFiles.random(file).use { handle ->
        if (handle.length() < 0x200) {
            return@use false
        }
        val header = ByteArray(0x200)
        handle.readFully(header)
        CartridgeHeaders.isGenesis(header)
    }

    private fun genesisEntry(file: File, name: String): Boolean =
        ZipEntrySource(file, name).use { CartridgeHeaders.isGenesis(it.read(0, 0x200)) }
}
