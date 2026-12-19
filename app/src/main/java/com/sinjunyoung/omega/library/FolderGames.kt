package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.probe.Ps3
import com.sinjunyoung.omega.probe.WiiUMeta
import com.sinjunyoung.omega.probe.WiiUNus
import com.sinjunyoung.omega.probe.Xbox360
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object FolderGames {
    const val EASYRPG_DATABASE = "rpg_rt.ldb"
    private const val EASYRPG_INI = "rpg_rt.ini"
    private const val RGSS_INI = "game.ini"
    private const val INI_LIMIT = 64 * 1024
    private val rgssArchives = setOf("rgssad", "rgss2a", "rgss3a")
    private val rgssScripts = setOf("scripts.rxdata", "scripts.rvdata", "scripts.rvdata2")

    private val pc98HardDisks = setOf("hdi", "nhd", "thd", "hdn", "slh", "hd4", "hd5", "hd9", "h01", "hdb", "vhd")
    private val pc98Floppies = setOf("hdm", "fdi", "fdd", "d88", "88d", "d98", "98d", "nfd", "2hd", "tfd", "dup", "xdf", "fim", "ddb", "dd6", "dcp", "dcu")
    val pc98Disks: Set<String> = pc98HardDisks + pc98Floppies
    private const val PC98_COMMAND = "cmd"
    private val pc98Folders = setOf("pc98", "pc9801", "pc9821", "pc9800", "nec98", "necpc98")

    fun isEasyRpgDatabase(file: File): Boolean = file.name.lowercase() == EASYRPG_DATABASE

    fun isRgssIni(file: File): Boolean = file.name.lowercase() == RGSS_INI && isRgssFolder(file.parentFile)

    fun folderGame(children: Array<File>): File? {
        wiiUTitle(children)?.let { return it }
        wiiUNus(children)?.let { return it }
        // A PS3 disc dump (PS3_DISC.SFB) or installed game (PARAM.SFO beside USRDIR/EBOOT.BIN): its PS3_GAME/ and USRDIR/ are not walked
        Ps3.folderGame(children)?.let { return it }
        val files = children.filter { it.isFile }
        // An extracted Xbox 360 game: its default.xex, and the folder's other executables and data are not walked
        files.firstOrNull(Xbox360::isDefaultXex)?.let { return it }
        files.firstOrNull(::isEasyRpgDatabase)?.let { return it }
        val ini = files.firstOrNull { it.name.lowercase() == RGSS_INI } ?: return null
        return ini.takeIf { isRgssFolder(it.parentFile) }
    }

    /** An extracted Wii U title (code/ with the .rpx, meta/ beside it): the .rpx, and its content/ is not walked. */
    private fun wiiUTitle(children: Array<File>): File? {
        val code = children.firstOrNull { it.isDirectory && it.name.equals("code", ignoreCase = true) } ?: return null
        val meta = children.firstOrNull { it.isDirectory && it.name.equals("meta", ignoreCase = true) } ?: return null
        if (WiiUMeta.titleId(meta)?.let(WiiUMeta::isGameTitleId) == false) {
            return null
        }
        return code.listFiles()?.filter { it.isFile && it.extension.equals("rpx", ignoreCase = true) }?.minByOrNull { it.name.lowercase() }
    }

    /** A NUS title (title.tmd, title.tik and the .app contents): its title.tmd, which Cemu loads. */
    private fun wiiUNus(children: Array<File>): File? {
        val tmd = children.firstOrNull { it.isFile && it.name.equals(WiiUNus.TMD_NAME, ignoreCase = true) } ?: return null
        if (!WiiUNus.isTitleTmd(tmd) || WiiUNus.titleId(tmd)?.let(WiiUMeta::isGameTitleId) == false) {
            return null
        }
        return tmd
    }

    /**
     * A Wii U update or DLC, extracted (code/ or content/ beside meta/) or in NUS form: no game of its own, so the
     * scanner neither lists it nor walks into it (its code/ holds an .rpx that would show up as a game).
     */
    fun isWiiUAddOn(children: Array<File>): Boolean {
        val meta = children.firstOrNull { it.isDirectory && it.name.equals("meta", ignoreCase = true) }
        if (meta != null && children.any { it.isDirectory && (it.name.equals("code", ignoreCase = true) || it.name.equals("content", ignoreCase = true)) }) {
            return WiiUMeta.titleId(meta)?.let(WiiUMeta::isGameTitleId) == false
        }
        val tmd = children.firstOrNull { it.isFile && it.name.equals(WiiUNus.TMD_NAME, ignoreCase = true) } ?: return false
        return WiiUNus.isTitleTmd(tmd) && WiiUNus.titleId(tmd)?.let(WiiUMeta::isGameTitleId) == false
    }

    // Path shape only (no file access, titles are asked for often): the scanner takes an .rpx from code/ only beside meta/.
    private fun isWiiUTitle(rom: RomEntry): Boolean =
        rom.file.extension.equals("rpx", ignoreCase = true) && rom.file.parentFile?.name.equals("code", ignoreCase = true)

    private fun isWiiUNus(rom: RomEntry): Boolean = rom.file.name.equals(WiiUNus.TMD_NAME, ignoreCase = true)

    private fun isRgssFolder(directory: File?): Boolean {
        val children = directory?.listFiles() ?: return false
        if (children.none { it.isFile && it.name.lowercase() == RGSS_INI }) {
            return false
        }
        if (children.any { it.isFile && it.extension.lowercase() in rgssArchives }) {
            return true
        }
        val data = children.firstOrNull { it.isDirectory && it.name.equals("data", ignoreCase = true) } ?: return false
        return data.listFiles().orEmpty().any { it.isFile && it.name.lowercase() in rgssScripts }
    }

    data class ArchiveGame(val system: GameSystem, val entry: String?)

    fun archiveGame(file: File): ArchiveGame? {
        val names = ZipNames.read(file)
            .map { it.replace('\\', '/') }
            .filter { !it.endsWith('/') }
        return easyRpgEntry(names)?.let { ArchiveGame(GameSystem.EASYRPG, decodeEntryName(it)) }
            ?: ArchiveGame(GameSystem.RGSS, null).takeIf { isRgssArchive(names) }
    }

    private fun easyRpgEntry(names: List<String>): String? = names
        .filter { it.substringAfterLast('/').lowercase() == EASYRPG_DATABASE && it.count { ch -> ch == '/' } <= 1 }
        .minByOrNull { it.length }

    private fun isRgssArchive(names: List<String>): Boolean {
        val lower = names.map { it.lowercase() }
        return RGSS_INI in lower &&
            lower.any { (!it.contains('/') && it.substringAfterLast('.') in rgssArchives) || (it.startsWith("data/") && it.removePrefix("data/") in rgssScripts) }
    }

    private fun decodeEntryName(raw: String): String {
        val bytes = raw.toByteArray(Charsets.ISO_8859_1)
        return decodeText(bytes, listOf(Charsets.UTF_8))
            ?: legacyCharset?.let { String(bytes, it) }
            ?: raw
    }

    private val legacyCharset: Charset? by lazy { charsets(listOf("MS949", "x-windows-949", "EUC-KR", "Shift_JIS")).firstOrNull() }

    /** The first charset that decodes the bytes without errors (a UTF-8 byte order mark is dropped). */
    private fun decodeText(bytes: ByteArray, charsets: List<Charset>): String? {
        val text = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) bytes.copyOfRange(3, bytes.size) else bytes
        return charsets.firstNotNullOfOrNull { charset ->
            runCatching {
                charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(text))
                    .toString()
            }.getOrNull()
        }
    }

    private fun charsets(vararg groups: List<String>): List<Charset> =
        groups.mapNotNull { names -> names.firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() } }

    // CP949 decodes nearly any Shift_JIS text into rare extended Hangul (ドラゴン -> 긤깋긕깛), so a title is tried as plain
    // KS X 1001 (EUC-KR) first, then Shift_JIS, and only then as CP949 for the extended syllables.
    private val titleCharsets: List<Charset> by lazy {
        charsets(listOf("UTF-8"), listOf("EUC-KR"), listOf("windows-31j", "Shift_JIS"), listOf("MS949", "x-windows-949"))
    }

    /** The title the game names itself: RPG_RT.ini [RPG_RT] GameTitle (EasyRPG) or Game.ini [Game] Title (RGSS). */
    fun embeddedTitle(rom: RomEntry): String? {
        val (section, key) = when (rom.system) {
            GameSystem.EASYRPG -> "rpg_rt" to "gametitle"
            GameSystem.RGSS -> "game" to "title"
            else -> return null
        }
        val bytes = runCatching { iniBytes(rom) }
            .onFailure { ScanLog.failed("title ini read", rom.file, it) }
            .getOrNull() ?: return null
        val text = titleText(bytes) ?: return null
        return iniValue(text, section, key)
    }

    private fun iniBytes(rom: RomEntry): ByteArray? {
        if (isFolderGame(rom)) {
            val name = if (rom.system == GameSystem.EASYRPG) EASYRPG_INI else RGSS_INI
            val ini = rom.file.parentFile?.listFiles()?.firstOrNull { it.isFile && it.name.lowercase() == name } ?: return null
            return if (ini.length() <= INI_LIMIT) RomFiles.readBytes(ini) else null
        }
        val target = if (rom.system == GameSystem.EASYRPG) {
            val names = ZipNames.read(rom.file).map { it.replace('\\', '/') }.filter { !it.endsWith('/') }
            val database = easyRpgEntry(names) ?: return null
            database.substringBeforeLast('/', "").let { if (it.isEmpty()) EASYRPG_INI else "${it.lowercase()}/$EASYRPG_INI" }
        } else {
            RGSS_INI
        }
        return ZipNames.readEntry(rom.file, INI_LIMIT) { it.replace('\\', '/').lowercase() == target }
    }

    internal fun titleText(bytes: ByteArray): String? = decodeText(bytes, titleCharsets)

    internal fun iniValue(text: String, section: String, key: String): String? {
        var current = ""
        var fallback: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.startsWith('[') && line.endsWith(']')) {
                current = line.substring(1, line.length - 1).trim().lowercase()
                continue
            }
            val separator = line.indexOf('=')
            if (separator <= 0 || line.substring(0, separator).trim().lowercase() != key) {
                continue
            }
            val value = line.substring(separator + 1).trim().trim('"').trim().takeIf { it.isNotEmpty() } ?: continue
            if (current == section) {
                return value
            }
            fallback = fallback ?: value
        }
        return fallback
    }

    fun isPc98Disk(file: File): Boolean = file.extension.lowercase() in pc98Disks

    fun isPc98Command(file: File): Boolean = file.extension.lowercase() == PC98_COMMAND && file.length() < 4096 &&
        runCatching { RomFiles.readText(file).trimStart().startsWith("np2kai", ignoreCase = true) }
            .onFailure { ScanLog.failed("pc98 command read", file, it) }
            .getOrDefault(false)

    fun isPc98(file: File): Boolean = isPc98Disk(file) || isPc98Command(file)

    fun isSystemFolder(directory: File?): Boolean =
        directory != null && directory.name.lowercase().filter { it.isLetterOrDigit() } in pc98Folders

    fun pc98Games(directory: File, files: List<File>): List<File> {
        val commands = files.filter(::isPc98Command)
        val disks = files.filter(::isPc98Disk)
        if (commands.isEmpty() && disks.isEmpty()) {
            return emptyList()
        }
        if (isSystemFolder(directory)) {
            val referenced = commands.flatMap(::commandDisks).toSet()
            return commands + disks.filter { it.name.lowercase() !in referenced }
        }
        commands.minByOrNull { it.name.lowercase() }?.let { return listOf(it) }
        return listOfNotNull(primaryDisk(disks))
    }

    private fun primaryDisk(disks: List<File>): File? =
        disks.filter { it.extension.lowercase() in pc98HardDisks }.minByOrNull { it.name.lowercase() }
            ?: disks.minByOrNull { it.name.lowercase() }

    private fun commandDisks(command: File): List<String> =
        Regex("\"([^\"]+)\"").findAll(runCatching { RomFiles.readText(command) }.onFailure { ScanLog.failed("pc98 command read", command, it) }.getOrDefault(""))
            .map { it.groupValues[1].substringAfterLast('/').substringAfterLast('\\').lowercase() }
            .toList()

    fun isFolderGame(rom: RomEntry): Boolean = when (rom.system) {
        GameSystem.EASYRPG, GameSystem.RGSS -> !rom.file.extension.equals("zip", ignoreCase = true)
        GameSystem.PC98 -> !isSystemFolder(rom.file.parentFile)
        GameSystem.WIIU -> isWiiUTitle(rom) || isWiiUNus(rom)
        GameSystem.XBOX360 -> Xbox360.isDefaultXex(rom.file)
        GameSystem.PS3 -> Ps3.isGameFile(rom.file)
        else -> false
    }

    fun isCompressedRgssArchive(rom: RomEntry): Boolean =
        rom.system == GameSystem.RGSS && rom.file.extension.equals("zip", ignoreCase = true) &&
            runCatching { ZipNames.hasCompressed(rom.file) }.getOrDefault(false)

    /** A Vita zip or VPK with compressed files: the core reads them out of it as the game goes, and a compressed one is inflated from its start again for every earlier part read. */
    fun isCompressedVitaArchive(rom: RomEntry): Boolean =
        rom.system == GameSystem.VITA && (rom.file.extension.equals("zip", ignoreCase = true) || rom.file.extension.equals("vpk", ignoreCase = true)) &&
            runCatching { ZipNames.hasCompressed(rom.file) }.getOrDefault(false)

    fun gameRoot(rom: RomEntry): File = when {
        !isFolderGame(rom) -> rom.file
        rom.system == GameSystem.WIIU && isWiiUNus(rom) -> rom.file.parentFile ?: rom.file
        rom.system == GameSystem.WIIU -> rom.file.parentFile?.parentFile ?: rom.file
        else -> rom.file.parentFile ?: rom.file
    }

    fun title(rom: RomEntry): String = if (isFolderGame(rom)) gameRoot(rom).name else rom.file.nameWithoutExtension

    fun container(rom: RomEntry): File? = gameRoot(rom).parentFile

    fun launchPath(rom: RomEntry): File {
        val entry = rom.archiveEntry
        if (rom.system == GameSystem.EASYRPG && entry != null && entry.contains('/')) {
            return File("${rom.file.path}#$entry")
        }
        return rom.file
    }
}
