package com.sinjunyoung.omega.coresetting

import android.content.Context
import android.content.SharedPreferences
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.video.ResolvedVideo

class CoreSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("omega_core_settings", Context.MODE_PRIVATE)

    init {
        if (!preferences.getBoolean(KEY_MIGRATED, false)) {
            migrate(context)
        }
    }

    fun own(scope: SettingScope, setting: CoreSetting): String? {
        if (!allowed(scope, setting)) {
            return null
        }
        return preferences.getString(key(scope, setting), null)?.takeIf { setting.accepts(scope.system, it) }
    }

    fun set(scope: SettingScope, setting: CoreSetting, value: String?) {
        if (!allowed(scope, setting)) {
            return
        }
        preferences.edit().apply {
            if (value == null) remove(key(scope, setting)) else putString(key(scope, setting), value)
        }.apply()
    }

    fun resolve(scope: SettingScope, setting: CoreSetting): ResolvedVideo<String> = firstIn(chainOf(scope), setting)

    fun inherited(scope: SettingScope, setting: CoreSetting): ResolvedVideo<String> = firstIn(chainOf(scope).drop(1), setting)

    fun isOn(scope: SettingScope, setting: CoreSetting): Boolean = resolve(scope, setting).value == CoreSetting.ON

    fun values(scope: SettingScope, target: SettingTarget, env: SettingEnv): List<CoreSettingValue> =
        CoreSetting.available(target).map { CoreSettingValue(it, resolve(scope, it).value, it.choices(env)) }

    fun options(scope: SettingScope, system: GameSystem, coreId: String?): Map<String, String> =
        CoreSetting.applied(system, coreId).fold(emptyMap<String, String>()) { all, setting ->
            all + CoreSettingMappings.options(coreId, setting, resolve(scope, setting).value)
        }

    private fun firstIn(layers: List<SettingScope>, setting: CoreSetting): ResolvedVideo<String> {
        for (layer in layers) {
            val value = own(layer, setting) ?: continue
            return ResolvedVideo(value, layer.origin, layer)
        }
        return ResolvedVideo(setting.default, ScopeLevel.Auto, null)
    }

    private fun allowed(scope: SettingScope, setting: CoreSetting): Boolean {
        val system = scope.system ?: return setting.allowedInGlobal
        return system in setting.systems
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun key(scope: SettingScope, setting: CoreSetting): String = "${scope.storageKey}:${setting.id}"

    /**
     * Cores, BIOS choices, the Wii controller and auto-loading used to be kept in their own files, each with
     * its own platform and game keys. They move here so every setting is stored and inherited the same way.
     */
    private fun migrate(context: Context) {
        val editor = preferences.edit()

        fun carry(target: String, value: String?) {
            if (value != null && !preferences.contains(target)) {
                editor.putString(target, value)
            }
        }

        val cores = context.getSharedPreferences("omega_cores", Context.MODE_PRIVATE)
        for ((name, value) in cores.all) {
            carry("$name:${CoreSetting.Core.id}", value as? String)
        }

        val bios = context.getSharedPreferences("omega_bios", Context.MODE_PRIVATE)
        for ((name, value) in bios.all) {
            val raw = value as? String ?: continue
            when {
                name == "neogeo_system" -> carry(platformKey(GameSystem.ARCADE, CoreSetting.NeoGeoBiosSetting), raw)
                name.startsWith("neogeo_game_") -> carry("game_${name.removePrefix("neogeo_game_")}:${CoreSetting.NeoGeoBiosSetting.id}", raw)
                name == "ps1_system" -> carry(platformKey(GameSystem.PS1, CoreSetting.Ps1Bios), raw)
                name.startsWith("ps1_game_") -> carry("game_${name.removePrefix("ps1_game_")}:${CoreSetting.Ps1Bios.id}", raw)
            }
        }

        val wii = context.getSharedPreferences("omega_wii_controller", Context.MODE_PRIVATE)
        for ((name, value) in wii.all) {
            carry("$name:${CoreSetting.WiiControllerSetting.id}", value as? String)
        }

        val game: SharedPreferences = context.getSharedPreferences("omega_game", Context.MODE_PRIVATE)
        if (game.contains(LEGACY_AUTO_LOAD)) {
            val on = game.getBoolean(LEGACY_AUTO_LOAD, false)
            carry("${SettingScope.Global.storageKey}:${CoreSetting.AutoLoadState.id}", if (on) CoreSetting.ON else CoreSetting.OFF)
        }

        editor.putBoolean(KEY_MIGRATED, true).apply()
    }

    private fun platformKey(system: GameSystem, setting: CoreSetting): String = "${SettingScope.Platform(system).storageKey}:${setting.id}"

    private companion object {
        const val KEY_MIGRATED = "migrated_choices_v1"
        const val LEGACY_AUTO_LOAD = "auto_load_state"
    }
}
