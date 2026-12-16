package com.sinjunyoung.omega.input

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope

data class ResolvedControl(val inputs: List<PhysicalInput>, val origin: ScopeLevel)

class ControlProfiles(context: Context) {
    private val preferences = context.getSharedPreferences("omega_controls", Context.MODE_PRIVATE)

    fun overrides(scope: SettingScope): Map<InputControl, PhysicalInput?> = decode(preferences.getString(scope.storageKey, null))

    fun presetNames(): List<String> = preferences.all.keys
        .filter { it.startsWith(PRESET_PREFIX) }
        .map { it.removePrefix(PRESET_PREFIX) }
        .sortedWith(String.CASE_INSENSITIVE_ORDER)

    fun matchingPreset(scope: SettingScope, available: Set<InputControl>): String? {
        val current = overrides(scope)
        if (current.isEmpty()) return null
        return presetNames().firstOrNull { preset(it).filterKeys { control -> control in available } == current }
    }

    fun savePreset(name: String, scope: SettingScope) {
        val values = resolve(scope)
            .filterValues { it.origin != ScopeLevel.Auto }
            .mapValues { it.value.inputs.firstOrNull() }
        preferences.edit().putString(PRESET_PREFIX + name, encode(values)).apply()
    }

    fun applyPreset(name: String, scope: SettingScope, available: Set<InputControl>) {
        save(scope, preset(name).filterKeys { it in available })
    }

    fun renamePreset(name: String, newName: String) {
        if (name == newName) return
        val stored = preferences.getString(PRESET_PREFIX + name, null) ?: return
        preferences.edit().remove(PRESET_PREFIX + name).putString(PRESET_PREFIX + newName, stored).apply()
    }

    fun deletePreset(name: String) {
        preferences.edit().remove(PRESET_PREFIX + name).apply()
    }

    fun bind(scope: SettingScope, control: InputControl, input: PhysicalInput?) {
        val updated = overrides(scope).toMutableMap()
        if (input != null) {
            updated.entries.removeAll { it.key != control && it.key.combo == control.combo && it.value == input }
        }
        updated[control] = input
        save(scope, updated)
    }

    fun clear(scope: SettingScope, control: InputControl) {
        save(scope, overrides(scope) - control)
    }

    fun reset(scope: SettingScope) {
        preferences.edit().remove(scope.storageKey).apply()
    }

    fun resolve(scope: SettingScope): Map<InputControl, ResolvedControl> {
        val table = InputBindings.automatic(scope.system).mapValues { ResolvedControl(it.value, ScopeLevel.Auto) }.toMutableMap()
        for (layer in layersFor(scope)) {
            for ((control, input) in overrides(layer)) {
                if (input != null) {
                    for (other in table.keys.filter { it.combo == control.combo }) {
                        val resolved = table.getValue(other)
                        if (input in resolved.inputs) {
                            table[other] = resolved.copy(inputs = resolved.inputs - input)
                        }
                    }
                }
                table[control] = ResolvedControl(listOfNotNull(input), layer.origin)
            }
        }
        return InputControl.entries.associateWith { table[it] ?: ResolvedControl(emptyList(), ScopeLevel.Auto) }
    }

    fun bindings(rom: RomEntry): InputBindings =
        InputBindings(resolve(SettingScope.Game(rom.system, rom.key)).mapValues { it.value.inputs })

    private fun layersFor(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(SettingScope.Global, scope)
        is SettingScope.Game -> listOf(SettingScope.Global, SettingScope.Platform(scope.system), scope)
    }

    private fun preset(name: String): Map<InputControl, PhysicalInput?> = decode(preferences.getString(PRESET_PREFIX + name, null))

    private fun decode(stored: String?): Map<InputControl, PhysicalInput?> {
        if (stored.isNullOrEmpty()) return emptyMap()
        val result = linkedMapOf<InputControl, PhysicalInput?>()
        for (entry in stored.split(SEPARATOR)) {
            val name = entry.substringBefore('=', "")
            val control = InputControl.of(name) ?: continue
            val value = entry.substringAfter('=', "")
            if (value == NONE) {
                result[control] = null
            } else {
                PhysicalInput.parse(value)?.let { result[control] = it }
            }
        }
        return result
    }

    private fun save(scope: SettingScope, values: Map<InputControl, PhysicalInput?>) {
        if (values.isEmpty()) {
            reset(scope)
            return
        }
        preferences.edit().putString(scope.storageKey, encode(values)).apply()
    }

    private fun encode(values: Map<InputControl, PhysicalInput?>): String =
        values.entries.joinToString(SEPARATOR) { (control, input) -> "${control.name}=${input?.id ?: NONE}" }

    private companion object {
        const val SEPARATOR = ","
        const val NONE = "-"
        const val PRESET_PREFIX = "preset:"
    }
}
