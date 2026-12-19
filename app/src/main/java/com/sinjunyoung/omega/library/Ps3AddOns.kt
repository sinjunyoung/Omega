package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.Ps3
import java.io.File

/**
 * A PS3 game's updates and DLC: the PKGs beside it for the same title ID that are not games. Omega asks before the game
 * starts whether to install the ones not installed yet; the core installs what [requestInstall] lists before it boots
 * the game (armsx3-libretro.patch) and adds each one it installed to [INSTALLED_LIST]. Those, and the ones the player
 * chose to skip, are not asked about again. All three lists are in the core's save folder (saves/PS3).
 */
object Ps3AddOns {
    const val INSTALL_LIST = "omega_install.txt"
    const val INSTALLED_LIST = "omega_installed.txt"
    private const val SKIPPED_LIST = "omega_skipped.txt"

    /** The updates and DLC beside [rom] not installed or skipped yet, by name. */
    fun find(rom: RomEntry, saves: File): List<File> {
        val titleId = titleId(rom) ?: return emptyList()
        val folder = rom.file.parentFile ?: return emptyList()
        val done = read(File(saves, INSTALLED_LIST)) + read(File(saves, SKIPPED_LIST))
        return folder.listFiles().orEmpty()
            .filter { it.isFile && it.extension.equals("pkg", ignoreCase = true) && it.path != rom.file.path && key(it) !in done }
            .filter { Ps3.pkgTitleId(it) == titleId && !Ps3.isGamePkg(it) }
            .sortedBy { it.name.lowercase() }
    }

    /** For the core to install, in this order, before it boots the game. */
    fun requestInstall(saves: File, files: List<File>) {
        saves.mkdirs()
        File(saves, INSTALL_LIST).writeText(files.joinToString("\n", postfix = "\n") { it.path })
    }

    fun skip(saves: File, files: List<File>) {
        saves.mkdirs()
        File(saves, SKIPPED_LIST).appendText(files.joinToString("\n", postfix = "\n", transform = ::key))
    }

    // A PKG by its name and size, as the core writes it into INSTALLED_LIST
    private fun key(file: File): String = "${file.name}|${file.length()}"

    private fun read(file: File): Set<String> = runCatching { file.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }.getOrDefault(emptySet())

    private fun titleId(rom: RomEntry): String? =
        if (rom.file.extension.equals("pkg", ignoreCase = true)) {
            Ps3.pkgTitleId(rom.file)
        } else {
            DiscProbe.probe(rom.file)?.serial ?: rom.gameCode?.uppercase()
        }
}
