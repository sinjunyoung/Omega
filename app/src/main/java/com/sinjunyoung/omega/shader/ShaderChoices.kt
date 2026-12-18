package com.sinjunyoung.omega.shader

import android.content.Context
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope
import org.json.JSONObject

sealed interface ShaderChoice {
    data object Off : ShaderChoice

    data class Preset(val path: String) : ShaderChoice
}

enum class ShaderSlot(val keyPrefix: String) {
    Pre("pre_"),
    Main(""),
}

data class ResolvedShader(val choice: ShaderChoice?, val level: ScopeLevel, val owner: SettingScope?, val parameters: Map<String, Float>) {
    val preset: String? get() = (choice as? ShaderChoice.Preset)?.path
}

data class ShaderSelection(val path: String, val parameters: Map<String, Float>)

class ShaderChoices(context: Context) {
    private val preferences = context.getSharedPreferences("omega_shaders", Context.MODE_PRIVATE)

    fun choice(scope: SettingScope, slot: ShaderSlot): ShaderChoice? = when (val value = preferences.getString(choiceKey(scope, slot), null)) {
        null -> null
        OFF -> ShaderChoice.Off
        else -> ShaderChoice.Preset(value)
    }

    fun setChoice(scope: SettingScope, slot: ShaderSlot, choice: ShaderChoice?) {
        preferences.edit().apply {
            val key = choiceKey(scope, slot)
            when (choice) {
                null -> remove(key)
                ShaderChoice.Off -> putString(key, OFF)
                is ShaderChoice.Preset -> putString(key, choice.path)
            }
            remove(parametersKey(scope, slot))
        }.apply()
    }

    fun parameters(scope: SettingScope, slot: ShaderSlot): Map<String, Float> {
        val stored = preferences.getString(parametersKey(scope, slot), null) ?: return emptyMap()
        val json = runCatching { JSONObject(stored) }.getOrNull() ?: return emptyMap()
        return json.keys().asSequence().associateWith { json.optDouble(it).toFloat() }.filterValues { !it.isNaN() }
    }

    fun setParameter(scope: SettingScope, slot: ShaderSlot, name: String, value: Float?) {
        val updated = parameters(scope, slot).toMutableMap()
        if (value == null) updated.remove(name) else updated[name] = value
        val editor = preferences.edit()
        if (updated.isEmpty()) {
            editor.remove(parametersKey(scope, slot))
        } else {
            editor.putString(parametersKey(scope, slot), JSONObject(updated.mapValues { it.value.toDouble() }).toString())
        }
        editor.apply()
    }

    fun resetParameters(scope: SettingScope, slot: ShaderSlot) {
        preferences.edit().remove(parametersKey(scope, slot)).apply()
    }

    fun resolve(scope: SettingScope, slot: ShaderSlot): ResolvedShader = firstChoice(chainOf(scope), slot)

    fun inherited(scope: SettingScope, slot: ShaderSlot): ResolvedShader = firstChoice(chainOf(scope).drop(1), slot)

    fun selections(scope: SettingScope): List<ShaderSelection> = ShaderSlot.entries.mapNotNull { slot ->
        val resolved = resolve(scope, slot)
        resolved.preset?.let { ShaderSelection(it, resolved.parameters) }
    }

    fun selections(rom: RomEntry): List<ShaderSelection> = selections(SettingScope.Game(rom.system, rom.key))

    private fun firstChoice(layers: List<SettingScope>, slot: ShaderSlot): ResolvedShader {
        for (layer in layers) {
            val choice = choice(layer, slot) ?: continue
            return ResolvedShader(choice, layer.origin, layer, parameters(layer, slot))
        }
        return ResolvedShader(null, ScopeLevel.Auto, null, emptyMap())
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun choiceKey(scope: SettingScope, slot: ShaderSlot): String = slot.keyPrefix + scope.storageKey

    private fun parametersKey(scope: SettingScope, slot: ShaderSlot): String = "params_${slot.keyPrefix}${scope.storageKey}"

    private companion object {
        const val OFF = "-"
    }
}
