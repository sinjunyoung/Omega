package com.sinjunyoung.omega.home

import android.content.Context

class HomeSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_home", Context.MODE_PRIVATE)

    var autoSystemFolders: Boolean
        get() = preferences.getBoolean(KEY_AUTO_FOLDERS, true)
        set(value) {
            preferences.edit().putBoolean(KEY_AUTO_FOLDERS, value).apply()
        }

    private companion object {
        const val KEY_AUTO_FOLDERS = "auto_system_folders"
    }
}
