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

    fun automatic(system: GameSystem): CoreDescriptor? {
        val cores = CoreRegistry.coresFor(system)
        return cores.firstOrNull(::isUsable) ?: cores.firstOrNull()
    }

    fun systemDefault(system: GameSystem): CoreDescriptor? = systemChoice(system) ?: automatic(system)

    fun resolve(rom: RomEntry): CoreDescriptor? = gameChoice(rom) ?: systemDefault(rom.system)

    fun isUsable(core: CoreDescriptor): Boolean =
        core.requiredSystemFiles.isEmpty() || core.requiredSystemFiles.any { File(paths.system, it).isFile }

    private fun systemKey(system: GameSystem): String = "system_${system.name}"

    private fun gameKey(rom: String): String = "game_$rom"
}
