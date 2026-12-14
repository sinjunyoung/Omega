package com.sinjunyoung.omega.backup

import android.content.Context

class BackupSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_backup", Context.MODE_PRIVATE)

    var mode: BackupMode
        get() = BackupMode.entries.firstOrNull { it.name == preferences.getString(KEY_MODE, null) } ?: BackupMode.Save
        set(value) {
            preferences.edit().putString(KEY_MODE, value.name).apply()
        }

    private companion object {
        const val KEY_MODE = "mode"
    }
}
