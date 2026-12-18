package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import java.io.File
import java.nio.charset.Charset

object FolderGames {
    const val EASYRPG_DATABASE = "rpg_rt.ldb"
    private const val RGSS_INI = "game.ini"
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
        val files = children.filter { it.isFile }
        files.firstOrNull(::isEasyRpgDatabase)?.let { return it }
        val ini = files.firstOrNull { it.name.lowercase() == RGSS_INI } ?: return null
        return ini.takeIf { isRgssFolder(it.parentFile) }
    }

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
        val utf8 = Charsets.UTF_8.newDecoder()
        return runCatching { utf8.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrNull()
            ?: legacyCharset()?.let { String(bytes, it) }
            ?: raw
    }

    private fun legacyCharset(): Charset? = listOf("MS949", "x-windows-949", "EUC-KR", "Shift_JIS")
        .firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }

    fun isPc98Disk(file: File): Boolean = file.extension.lowercase() in pc98Disks

    fun isPc98Command(file: File): Boolean = file.extension.lowercase() == PC98_COMMAND && file.length() < 4096 &&
        runCatching { file.readText().trimStart().startsWith("np2kai", ignoreCase = true) }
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
        Regex("\"([^\"]+)\"").findAll(runCatching { command.readText() }.onFailure { ScanLog.failed("pc98 command read", command, it) }.getOrDefault(""))
            .map { it.groupValues[1].substringAfterLast('/').substringAfterLast('\\').lowercase() }
            .toList()

    fun isFolderGame(rom: RomEntry): Boolean = when (rom.system) {
        GameSystem.EASYRPG, GameSystem.RGSS -> !rom.file.extension.equals("zip", ignoreCase = true)
        GameSystem.PC98 -> !isSystemFolder(rom.file.parentFile)
        else -> false
    }

    fun isCompressedRgssArchive(rom: RomEntry): Boolean =
        rom.system == GameSystem.RGSS && rom.file.extension.equals("zip", ignoreCase = true) &&
            runCatching { ZipNames.hasCompressed(rom.file) }.getOrDefault(false)

    fun gameRoot(rom: RomEntry): File = if (isFolderGame(rom)) rom.file.parentFile ?: rom.file else rom.file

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
