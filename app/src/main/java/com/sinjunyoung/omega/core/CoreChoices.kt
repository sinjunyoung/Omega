package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.SettingScope
import java.io.File

class CoreChoices(context: Context, private val paths: AppPaths) {
    private val store = CoreSettingsStore(context)

    /** The core chosen for [scope] or inherited from above it; null when it is left automatic. */
    fun chosen(scope: SettingScope): CoreDescriptor? {
        val system = scope.system ?: return null
        return CoreRegistry.byId(system, store.resolve(scope, CoreSetting.Core).value)
    }

    fun automatic(system: GameSystem, rom: RomEntry? = null): CoreDescriptor? {
        val cores = CoreRegistry.coresFor(system)
        return cores.firstOrNull { isUsable(it, rom) } ?: cores.firstOrNull()
    }

    fun systemDefault(system: GameSystem, rom: RomEntry? = null): CoreDescriptor? =
        chosen(SettingScope.Platform(system)) ?: automatic(system, rom)

    fun resolve(rom: RomEntry): CoreDescriptor? {
        val chosen = chosen(SettingScope.Game(rom.system, rom.key)) ?: automatic(rom.system, rom)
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

    private companion object {
        val JAPAN = setOf("SLPS", "SLPM", "SCPS", "SCPM", "SIPS", "PAPX", "SLKA", "SCAJ", "SLAJ")
        val AMERICA = setOf("SLUS", "SCUS", "PAPU")
        val EUROPE = setOf("SLES", "SCES", "SCED", "SLED")
    }
}
