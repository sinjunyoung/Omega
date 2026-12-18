package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.net.NetCache
import com.sinjunyoung.omega.net.SmbFile
import com.sinjunyoung.omega.probe.VitaContent
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class RomPreparer(private val paths: AppPaths) {
    fun prepare(rom: RomEntry): File {
        networkFolder(rom)?.let { root -> return copyFolderGame(rom, root) }
        when (rom.system) {
            GameSystem.EASYRPG, GameSystem.RGSS -> return FolderGames.launchPath(rom)
            GameSystem.PC98 -> Pc98Font(paths.system).select(FolderGames.gameRoot(rom).takeIf { FolderGames.isFolderGame(rom) })
            else -> Unit
        }
        val entry = rom.archiveEntry ?: return rom.file
        paths.running.listFiles()?.forEach { it.delete() }
        val extension = entry.substringAfterLast('.', "")
        val target = File(paths.running, "${rom.title}.$extension")
        if (RomFiles.isNetwork(rom.file)) {
            ZipNames.open(rom.file, entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            return target
        }
        ZipFile(rom.file).use { zip ->
            val zipEntry = zip.getEntry(entry) ?: throw IOException("$entry not found in ${rom.file.name}")
            zip.getInputStream(zipEntry).use { input ->
                target.outputStream().use { input.copyTo(it) }
            }
        }
        return target
    }

    /**
     * A folder game on a network share (an EasyRPG, RGSS or PC-98 folder, an extracted Wii U title,
     * a Vita eboot.bin folder): the folder is copied to the device and the game runs from the copy,
     * as its core walks the folder. The same game kept as a zip runs straight from the share.
     */
    private fun copyFolderGame(rom: RomEntry, root: SmbFile): File {
        val local = NetCache.copyGame(root, paths.network)
        val inside = rom.file.path.removePrefix(root.path).trimStart('/')
        val copied = RomEntry(File(local, inside), rom.system, rom.archiveEntry, rom.identification, rom.customTitle)
        return when (rom.system) {
            GameSystem.EASYRPG, GameSystem.RGSS -> FolderGames.launchPath(copied)
            GameSystem.PC98 -> {
                Pc98Font(paths.system).select(local)
                copied.file
            }
            else -> copied.file
        }
    }

    companion object {
        /** The folder a network game has to be copied from before it runs, or null when it runs in place. */
        fun networkFolder(rom: RomEntry): SmbFile? {
            if (!RomFiles.isNetwork(rom.file)) {
                return null
            }
            val root = when {
                FolderGames.isFolderGame(rom) -> FolderGames.gameRoot(rom)
                rom.system == GameSystem.VITA && VitaContent.isEbootPath(rom.file) -> rom.file.parentFile
                else -> null
            } ?: return null
            return root as? SmbFile ?: SmbFile.at(root.path)
        }
    }
}
