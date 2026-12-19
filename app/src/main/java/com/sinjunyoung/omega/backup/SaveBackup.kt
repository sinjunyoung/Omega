package com.sinjunyoung.omega.backup

import android.content.Context
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.probe.ByteSource
import com.sinjunyoung.omega.probe.CtrImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class BackupMode(val suffix: String) {
    Save("_SAVE"),
    State("_STATE"),
}

data class BackupEntry(val id: String, val mode: BackupMode, val modified: Long)

class SaveBackup(private val context: Context) {
    private val paths = AppPaths(context)

    suspend fun backup(rom: RomEntry, mode: BackupMode) {
        val files = withContext(Dispatchers.IO) { collect(rom, mode) }
        if (files.isEmpty()) {
            throw FileNotFoundException(rom.title)
        }
        val drive = drive()
        withContext(Dispatchers.IO) {
            val folder = folder(drive, rom.system)
            val name = fileName(rom, mode)
            val existing = drive.files(folder).filter { it.name == name }
            val zip = File(paths.running, "backup-${System.nanoTime()}.zip")
            try {
                zip(files, zip)
                drive.upload(name, folder, zip)
            } finally {
                zip.delete()
            }
            existing.forEach { runCatching { drive.delete(it.id) } }
        }
    }

    suspend fun latest(rom: RomEntry, mode: BackupMode): BackupEntry? {
        val drive = drive()
        return withContext(Dispatchers.IO) {
            val name = fileName(rom, mode)
            drive.files(folder(drive, rom.system))
                .filter { it.name == name }
                .maxByOrNull { it.modified }
                ?.let { BackupEntry(it.id, mode, it.modified) }
        }
    }

    suspend fun restore(rom: RomEntry, entry: BackupEntry) {
        val drive = drive()
        withContext(Dispatchers.IO) {
            val zip = File(paths.running, "restore-${System.nanoTime()}.zip")
            try {
                drive.download(entry.id, zip)
                extract(rom, zip)
            } finally {
                zip.delete()
            }
        }
    }

    private suspend fun drive(): GoogleDrive = GoogleDrive(GoogleAuth.token(context))

    private fun folder(drive: GoogleDrive, system: GameSystem): String =
        drive.folder(system.name, drive.folder(ROOT_FOLDER, null))

    private fun fileName(rom: RomEntry, mode: BackupMode): String = "${rom.title}${mode.suffix}.zip"

    private fun collect(rom: RomEntry, mode: BackupMode): Map<String, File> = when (mode) {
        BackupMode.Save -> saveFiles(rom)
        BackupMode.State -> stateFiles(rom)
    }

    private fun saveFiles(rom: RomEntry): Map<String, File> {
        val root = paths.saves
        val result = linkedMapOf<String, File>()
        root.listFiles()
            ?.filter { it.isFile && it.nameWithoutExtension == rom.title && !it.name.endsWith(BACKUP_SUFFIX) }
            ?.forEach { result["$SAVES/${it.name}"] = it }
        gameFolders(rom).forEach { folder ->
            folder.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(BACKUP_SUFFIX) }
                .forEach { result["$SAVES/${it.relativeTo(root).invariantSeparatorsPath}"] = it }
        }
        return result
    }

    private fun gameFolders(rom: RomEntry): List<File> = when (rom.system) {
        GameSystem.PSP -> {
            val code = rom.gameCode?.uppercase()
            if (code.isNullOrEmpty()) {
                emptyList()
            } else {
                File(paths.saves, "PSP/SAVEDATA").listFiles()?.filter { it.isDirectory && it.name.uppercase().startsWith(code) }.orEmpty()
            }
        }
        GameSystem.VITA -> {
            val code = rom.gameCode?.uppercase()
            if (code.isNullOrEmpty()) {
                emptyList()
            } else {
                File(paths.saves, "Vita/vita3k/ux0/user").listFiles().orEmpty()
                    .map { File(it, "savedata/$code") }
                    .filter { it.isDirectory }
            }
        }
        GameSystem.N3DS -> {
            val titleId = runCatching { ByteSource.open(rom.file, rom.archiveEntry).use { CtrImage.titleId(it) } }.getOrNull()
            if (titleId == null) {
                emptyList()
            } else {
                val high = titleId.substring(0, 8)
                val low = titleId.substring(8)
                File(paths.saves, "Azahar/sdmc/Nintendo 3DS").listFiles().orEmpty()
                    .flatMap { it.listFiles().orEmpty().toList() }
                    .map { File(it, "title/$high/$low") }
                    .filter { it.isDirectory }
            }
        }
        // RPCS3 keeps a game's saves in dev_hdd0/home/<user>/savedata/, one folder per save, named from the title ID on
        GameSystem.PS3 -> {
            val code = rom.gameCode?.uppercase()
            if (code.isNullOrEmpty()) {
                emptyList()
            } else {
                File(paths.saves, "PS3/dev_hdd0/home").listFiles().orEmpty()
                    .flatMap { File(it, "savedata").listFiles().orEmpty().toList() }
                    .filter { it.isDirectory && it.name.uppercase().startsWith(code) }
            }
        }
        // Xenia keeps a game's saves in content/<profile XUID>/<title ID>/00000001 (ContentManager::ResolvePackageRoot)
        GameSystem.XBOX360 -> {
            val code = rom.gameCode?.uppercase()
            if (code.isNullOrEmpty()) {
                emptyList()
            } else {
                File(paths.saves, "Xbox360/content").listFiles().orEmpty()
                    .map { File(it, "$code/00000001") }
                    .filter { it.isDirectory }
            }
        }
        else -> emptyList()
    }

    private fun stateFiles(rom: RomEntry): Map<String, File> {
        val result = linkedMapOf<String, File>()
        StateStore.directories(paths.states, rom).forEach { (core, directory) ->
            directory.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.forEach { result["$STATES/$core/${it.name}"] = it }
        }
        return result
    }

    private fun zip(files: Map<String, File>, target: File) {
        target.parentFile?.mkdirs()
        ZipOutputStream(target.outputStream().buffered()).use { output ->
            files.forEach { (name, file) ->
                output.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                file.inputStream().use { it.copyTo(output) }
                output.closeEntry()
            }
        }
    }

    private fun extract(rom: RomEntry, zip: File) {
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (!entry.isDirectory) {
                    target(rom, entry.name)?.let { file ->
                        file.parentFile?.mkdirs()
                        if (entry.name.startsWith("$SAVES/") && file.isFile) {
                            file.copyTo(File(file.path + BACKUP_SUFFIX), overwrite = true)
                        }
                        val temporary = File(file.path + ".tmp")
                        temporary.outputStream().use { input.copyTo(it) }
                        if (entry.time > 0) {
                            temporary.setLastModified(entry.time)
                        }
                        if (!temporary.renameTo(file)) {
                            file.delete()
                            temporary.renameTo(file)
                        }
                    }
                }
                input.closeEntry()
            }
        }
    }

    private fun target(rom: RomEntry, name: String): File? {
        val parts = name.split('/')
        val (base, relative) = when {
            parts.size >= 2 && parts[0] == SAVES -> paths.saves to parts.drop(1).joinToString("/")
            parts.size == 3 && parts[0] == STATES -> StateStore.directory(paths.states, rom, parts[1]) to parts[2]
            else -> return null
        }
        val file = File(base, relative)
        return file.takeIf { it.canonicalPath.startsWith(base.canonicalPath + File.separator) }
    }

    private companion object {
        const val ROOT_FOLDER = "Omega"
        const val SAVES = "saves"
        const val STATES = "states"
        const val BACKUP_SUFFIX = ".backup"
    }
}
