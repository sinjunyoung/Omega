package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.SettingScope
import java.io.File
import java.nio.file.Files

/**
 * The PS1 cores have no option to name a BIOS file, so the BIOS chosen in the settings is handed over by
 * giving the core a system folder in which every BIOS name it looks for points at the chosen file.
 */
class Ps1SystemFolder(context: Context, private val systemDir: File) {
    private val store = CoreSettingsStore(context)
    private val viewDir = File(context.cacheDir, "ps1_system")

    /** The system folder to give the core for [rom]: the normal one unless a PS1 BIOS was chosen. */
    fun systemDirFor(rom: RomEntry): File {
        if (rom.system != GameSystem.PS1) {
            return systemDir
        }
        val chosen = store.resolve(SettingScope.Game(rom.system, rom.key), CoreSetting.Ps1Bios).value
        if (chosen == CoreSetting.AUTO) {
            return systemDir
        }
        val source = File(systemDir, chosen).takeIf { it.isFile } ?: return systemDir
        return runCatching { buildView(source) }.getOrDefault(systemDir)
    }

    private fun buildView(source: File): File {
        viewDir.mkdirs()
        // Entries are links (or copies), so they are removed one by one and never followed.
        viewDir.listFiles()?.forEach { Files.delete(it.toPath()) }
        val replaced = BiosCatalog.filesFor(GameSystem.PS1).map { it.fileName.lowercase() }.toSet()
        systemDir.listFiles()?.filter { it.name.lowercase() !in replaced }?.forEach { entry ->
            Files.createSymbolicLink(File(viewDir, entry.name).toPath(), entry.toPath())
        }
        for (name in replaced) {
            Files.createSymbolicLink(File(viewDir, name).toPath(), source.toPath())
        }
        return viewDir
    }
}
