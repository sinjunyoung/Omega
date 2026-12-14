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

data class ResolvedShader(val choice: ShaderChoice?, val level: ScopeLevel, val owner: SettingScope?, val parameters: Map<String, Float>) {
    val preset: String? get() = (choice as? ShaderChoice.Preset)?.path
}

class ShaderChoices(context: Context) {
    private val preferences = context.getSharedPreferences("omega_shaders", Context.MODE_PRIVATE)

    fun choice(scope: SettingScope): ShaderChoice? = when (val value = preferences.getString(scope.storageKey, null)) {
        null -> null
        OFF -> ShaderChoice.Off
        else -> ShaderChoice.Preset(value)
    }

    fun setChoice(scope: SettingScope, choice: ShaderChoice?) {
        preferences.edit().apply {
            when (choice) {
                null -> remove(scope.storageKey)
                ShaderChoice.Off -> putString(scope.storageKey, OFF)
                is ShaderChoice.Preset -> putString(scope.storageKey, choice.path)
            }
            remove(parametersKey(scope))
        }.apply()
    }

    fun parameters(scope: SettingScope): Map<String, Float> {
        val stored = preferences.getString(parametersKey(scope), null) ?: return emptyMap()
        val json = runCatching { JSONObject(stored) }.getOrNull() ?: return emptyMap()
        return json.keys().asSequence().associateWith { json.optDouble(it).toFloat() }.filterValues { !it.isNaN() }
    }

    fun setParameter(scope: SettingScope, name: String, value: Float?) {
        val updated = parameters(scope).toMutableMap()
        if (value == null) updated.remove(name) else updated[name] = value
        val editor = preferences.edit()
        if (updated.isEmpty()) {
            editor.remove(parametersKey(scope))
        } else {
            editor.putString(parametersKey(scope), JSONObject(updated.mapValues { it.value.toDouble() }).toString())
        }
        editor.apply()
    }

    fun resetParameters(scope: SettingScope) {
        preferences.edit().remove(parametersKey(scope)).apply()
    }

    fun resolve(scope: SettingScope): ResolvedShader {
        for (layer in chainOf(scope)) {
            val choice = choice(layer) ?: continue
            return ResolvedShader(choice, layer.origin, layer, parameters(layer))
        }
        return ResolvedShader(null, ScopeLevel.Auto, null, emptyMap())
    }

    fun resolve(rom: RomEntry): ResolvedShader = resolve(SettingScope.Game(rom.system, rom.key))

    fun inherited(scope: SettingScope): ResolvedShader {
        val lower = chainOf(scope).drop(1)
        for (layer in lower) {
            val choice = choice(layer) ?: continue
            return ResolvedShader(choice, layer.origin, layer, parameters(layer))
        }
        return ResolvedShader(null, ScopeLevel.Auto, null, emptyMap())
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun parametersKey(scope: SettingScope): String = "params_${scope.storageKey}"

    private companion object {
        const val OFF = "-"
    }
}
