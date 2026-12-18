package com.sinjunyoung.omega.coresetting

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.scope.ScopeLevel
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.video.ResolvedVideo

class CoreSettingsStore(context: Context) {
    private val preferences = context.getSharedPreferences("omega_core_settings", Context.MODE_PRIVATE)

    fun own(scope: SettingScope, setting: CoreSetting): String? {
        if (!allowed(scope, setting)) {
            return null
        }
        return preferences.getString(key(scope, setting), null)?.takeIf { setting.choice(it) != null }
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

    fun values(scope: SettingScope, system: GameSystem, coreId: String?): List<CoreSettingValue> =
        CoreSetting.available(system, coreId).map { CoreSettingValue(it, resolve(scope, it).value) }

    fun options(scope: SettingScope, system: GameSystem, coreId: String?): Map<String, String> =
        values(scope, system, coreId).fold(emptyMap<String, String>()) { all, item -> all + CoreSettingMappings.options(coreId, item.setting, item.value) }

    private fun firstIn(layers: List<SettingScope>, setting: CoreSetting): ResolvedVideo<String> {
        for (layer in layers) {
            val value = own(layer, setting) ?: continue
            return ResolvedVideo(value, layer.origin, layer)
        }
        return ResolvedVideo(setting.default, ScopeLevel.Auto, null)
    }

    private fun allowed(scope: SettingScope, setting: CoreSetting): Boolean {
        val system = scope.system ?: return false
        return system in setting.systems
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun key(scope: SettingScope, setting: CoreSetting): String = "${scope.storageKey}:${setting.id}"
}
