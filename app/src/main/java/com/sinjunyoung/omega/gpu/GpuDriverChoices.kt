package com.sinjunyoung.omega.gpu

import android.content.Context
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope

sealed interface GpuDriverChoice {
    data object System : GpuDriverChoice

    data class Custom(val id: String) : GpuDriverChoice
}

data class ResolvedGpuDriver(val choice: GpuDriverChoice?, val level: ScopeLevel, val owner: SettingScope?)

class GpuDriverChoices(context: Context) {
    private val preferences = context.getSharedPreferences("omega_gpu_driver", Context.MODE_PRIVATE)

    fun choice(scope: SettingScope): GpuDriverChoice? = when (val value = preferences.getString(scope.storageKey, null)) {
        null -> null
        SYSTEM -> GpuDriverChoice.System
        else -> GpuDriverChoice.Custom(value)
    }

    fun setChoice(scope: SettingScope, choice: GpuDriverChoice?) {
        preferences.edit().apply {
            when (choice) {
                null -> remove(scope.storageKey)
                GpuDriverChoice.System -> putString(scope.storageKey, SYSTEM)
                is GpuDriverChoice.Custom -> putString(scope.storageKey, choice.id)
            }
        }.apply()
    }

    fun resolve(scope: SettingScope): ResolvedGpuDriver = firstIn(chainOf(scope))

    fun resolve(rom: RomEntry): ResolvedGpuDriver = resolve(SettingScope.Game(rom.system, rom.key))

    fun inherited(scope: SettingScope): ResolvedGpuDriver = firstIn(chainOf(scope).drop(1))

    private fun firstIn(layers: List<SettingScope>): ResolvedGpuDriver {
        for (layer in layers) {
            val choice = choice(layer) ?: continue
            return ResolvedGpuDriver(choice, layer.origin, layer)
        }
        return ResolvedGpuDriver(null, ScopeLevel.Auto, null)
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private companion object {
        const val SYSTEM = "system"
    }
}
