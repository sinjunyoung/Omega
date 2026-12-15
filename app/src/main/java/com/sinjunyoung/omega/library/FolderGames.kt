package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipFile

object FolderGames {
    const val EASYRPG_DATABASE = "rpg_rt.ldb"

    private val pc98HardDisks = setOf("hdi", "nhd", "thd", "hdn", "slh", "hd4", "hd5", "hd9", "h01", "hdb", "vhd")
    private val pc98Floppies = setOf("hdm", "fdi", "fdd", "d88", "88d", "d98", "98d", "nfd", "2hd", "tfd", "dup", "xdf", "fim", "ddb", "dd6", "dcp", "dcu")
    val pc98Disks: Set<String> = pc98HardDisks + pc98Floppies
    private const val PC98_COMMAND = "cmd"
    private val pc98Folders = setOf("pc98", "pc9801", "pc9821", "pc9800", "nec98", "necpc98")

    fun isEasyRpgDatabase(file: File): Boolean = file.name.lowercase() == EASYRPG_DATABASE

    fun easyRpgDatabase(children: Array<File>): File? =
        children.firstOrNull { it.isFile && isEasyRpgDatabase(it) }

    fun easyRpgZipEntry(file: File): String? = try {
        ZipFile(file, Charsets.ISO_8859_1).use { zip ->
            zip.entries().asSequence()
                .filter { !it.isDirectory }
                .map { it.name.replace('\\', '/') }
                .filter { it.substringAfterLast('/').lowercase() == EASYRPG_DATABASE && it.count { ch -> ch == '/' } <= 1 }
                .minByOrNull { it.length }
                ?.let(::decodeEntryName)
        }
    } catch (e: Exception) {
        null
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
        runCatching { file.readText().trimStart().startsWith("np2kai", ignoreCase = true) }.getOrDefault(false)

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
        Regex("\"([^\"]+)\"").findAll(runCatching { command.readText() }.getOrDefault(""))
            .map { it.groupValues[1].substringAfterLast('/').substringAfterLast('\\').lowercase() }
            .toList()

    fun isFolderGame(rom: RomEntry): Boolean = when (rom.system) {
        GameSystem.EASYRPG -> !rom.file.extension.equals("zip", ignoreCase = true)
        GameSystem.PC98 -> !isSystemFolder(rom.file.parentFile)
        else -> false
    }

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
