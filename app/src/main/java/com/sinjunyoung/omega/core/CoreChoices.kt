package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.library.RomEntry
import java.io.File

class CoreChoices(context: Context, private val paths: AppPaths) {
    private val preferences = context.getSharedPreferences("omega_cores", Context.MODE_PRIVATE)

    fun systemChoice(system: GameSystem): CoreDescriptor? =
        CoreRegistry.byId(system, preferences.getString(systemKey(system), null))

    fun setSystemChoice(system: GameSystem, core: CoreDescriptor?) {
        preferences.edit().apply {
            if (core == null) remove(systemKey(system)) else putString(systemKey(system), core.id)
        }.apply()
    }

    fun gameChoice(rom: RomEntry): CoreDescriptor? =
        CoreRegistry.byId(rom.system, preferences.getString(gameKey(rom.key), null))

    fun setGameChoice(rom: RomEntry, core: CoreDescriptor?) {
        preferences.edit().apply {
            if (core == null) remove(gameKey(rom.key)) else putString(gameKey(rom.key), core.id)
        }.apply()
    }

    fun automatic(system: GameSystem, rom: RomEntry? = null): CoreDescriptor? {
        val cores = CoreRegistry.coresFor(system)
        return cores.firstOrNull { isUsable(it, rom) } ?: cores.firstOrNull()
    }

    fun systemDefault(system: GameSystem, rom: RomEntry? = null): CoreDescriptor? = systemChoice(system) ?: automatic(system, rom)

    fun resolve(rom: RomEntry): CoreDescriptor? {
        val chosen = gameChoice(rom) ?: systemDefault(rom.system, rom)
        val extension = extensionOf(rom)
        if (chosen == null || chosen.supports(extension)) {
            return chosen
        }
        return CoreRegistry.coresFor(rom.system).firstOrNull { it.supports(extension) && isUsable(it, rom) } ?: chosen
    }

    private fun extensionOf(rom: RomEntry): String =
        (rom.archiveEntry?.substringAfterLast('/') ?: rom.file.name).substringAfterLast('.', "")

    fun isUsable(core: CoreDescriptor, rom: RomEntry? = null): Boolean {
        if (core.requiredSystemFiles.isEmpty()) {
            return true
        }
        val regional = core.regionalSystemFiles[rom?.gameCode?.let(::regionOf)]
        val candidates = regional?.let(::listOf) ?: core.requiredSystemFiles
        return candidates.any { File(paths.system, it).isFile }
    }

    private fun regionOf(code: String): Region? {
        val prefix = code.uppercase().take(4)
        return when {
            prefix in JAPAN -> Region.JAPAN
            prefix in AMERICA -> Region.AMERICA
            prefix in EUROPE -> Region.EUROPE
            else -> null
        }
    }

    private fun systemKey(system: GameSystem): String = "system_${system.name}"

    private fun gameKey(rom: String): String = "game_$rom"

    private companion object {
        val JAPAN = setOf("SLPS", "SLPM", "SCPS", "SCPM", "SIPS", "PAPX", "SLKA", "SCAJ", "SLAJ")
        val AMERICA = setOf("SLUS", "SCUS", "PAPU")
        val EUROPE = setOf("SLES", "SCES", "SCED", "SLED")
    }
}
