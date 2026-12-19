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

    fun resolve(scope: SettingScope): ResolvedGpuDriver = firstIn(scope.chain())

    fun resolve(rom: RomEntry): ResolvedGpuDriver = resolve(SettingScope.Game(rom.system, rom.key))

    fun inherited(scope: SettingScope): ResolvedGpuDriver = firstIn(scope.chain().drop(1))

    private fun firstIn(layers: List<SettingScope>): ResolvedGpuDriver {
        for (layer in layers) {
            val choice = choice(layer) ?: continue
            return ResolvedGpuDriver(choice, layer.origin, layer)
        }
        return ResolvedGpuDriver(null, ScopeLevel.Auto, null)
    }

    private companion object {
        const val SYSTEM = "system"
    }
}
