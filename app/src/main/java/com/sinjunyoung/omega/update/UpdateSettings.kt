package com.sinjunyoung.omega.update

import android.content.Context

class UpdateSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_updates", Context.MODE_PRIVATE)

    var appAuto: Boolean
        get() = preferences.getBoolean(KEY_APP, true)
        set(value) = preferences.edit().putBoolean(KEY_APP, value).apply()

    var coresAuto: Boolean
        get() = preferences.getBoolean(KEY_CORES, true)
        set(value) = preferences.edit().putBoolean(KEY_CORES, value).apply()

    var gamedbAuto: Boolean
        get() = preferences.getBoolean(KEY_GAMEDB, true)
        set(value) = preferences.edit().putBoolean(KEY_GAMEDB, value).apply()

    var shadersAuto: Boolean
        get() = preferences.getBoolean(KEY_SHADERS, true)
        set(value) = preferences.edit().putBoolean(KEY_SHADERS, value).apply()

    var wifiOnly: Boolean
        get() = preferences.getBoolean(KEY_WIFI_ONLY, false)
        set(value) = preferences.edit().putBoolean(KEY_WIFI_ONLY, value).apply()

    var lastCheck: Long
        get() = preferences.getLong(KEY_LAST_CHECK, 0L)
        set(value) = preferences.edit().putLong(KEY_LAST_CHECK, value).apply()

    private companion object {
        const val KEY_APP = "app_auto"
        const val KEY_CORES = "cores_auto"
        const val KEY_GAMEDB = "gamedb_auto"
        const val KEY_SHADERS = "shaders_auto"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_LAST_CHECK = "last_check"
    }
}
