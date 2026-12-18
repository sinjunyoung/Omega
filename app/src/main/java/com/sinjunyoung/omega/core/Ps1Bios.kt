package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.library.RomEntry
import java.io.File
import java.nio.file.Files

/**
 * Which PS1 BIOS a game starts with. A game uses its own choice, then the platform's, and with neither
 * the core picks one by the game's region as before.
 *
 * The PS1 cores have no option to name a BIOS file, so the chosen file is handed over by giving the
 * core a system folder in which every BIOS name it looks for points at the chosen file.
 */
class Ps1BiosChoices(context: Context, private val systemDir: File) {
    private val preferences = context.getSharedPreferences("omega_bios", Context.MODE_PRIVATE)
    private val viewDir = File(context.cacheDir, "ps1_system")

    /** The PS1 BIOS files that are present in the system folder. */
    fun available(): List<BiosFile> = BiosCatalog.filesFor(GameSystem.PS1).filter { File(systemDir, it.path).isFile }

    fun systemChoice(): String? = known(preferences.getString(SYSTEM_KEY, null))

    fun setSystemChoice(fileName: String?) = store(SYSTEM_KEY, fileName)

    fun gameChoice(rom: RomEntry): String? = known(preferences.getString(gameKey(rom.key), null))

    fun setGameChoice(rom: RomEntry, fileName: String?) = store(gameKey(rom.key), fileName)

    fun resolve(rom: RomEntry): String? = gameChoice(rom) ?: systemChoice()

    /** The system folder to give the core for [rom]: the normal one unless a PS1 BIOS was chosen. */
    fun systemDirFor(rom: RomEntry): File {
        if (rom.system != GameSystem.PS1) {
            return systemDir
        }
        val source = resolve(rom)?.let { File(systemDir, it) }?.takeIf { it.isFile } ?: return systemDir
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

    private fun known(fileName: String?): String? =
        fileName?.takeIf { name -> BiosCatalog.filesFor(GameSystem.PS1).any { it.fileName == name } }

    private fun store(key: String, fileName: String?) {
        preferences.edit().apply {
            if (fileName == null) remove(key) else putString(key, fileName)
        }.apply()
    }

    private fun gameKey(rom: String): String = "ps1_game_$rom"

    private companion object {
        const val SYSTEM_KEY = "ps1_system"
    }
}
