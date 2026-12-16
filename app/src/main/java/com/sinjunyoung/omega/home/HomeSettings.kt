package com.sinjunyoung.omega.home

import android.content.Context

enum class TileSize(val rowsOnShortSide: Float) {
    SMALL(4.2f),
    NORMAL(3.2f),
    LARGE(2.4f),
}

class HomeSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_home", Context.MODE_PRIVATE)

    var autoSystemFolders: Boolean
        get() = preferences.getBoolean(KEY_AUTO_FOLDERS, true)
        set(value) {
            preferences.edit().putBoolean(KEY_AUTO_FOLDERS, value).apply()
        }

    var tileSize: TileSize
        get() = TileSize.entries.firstOrNull { it.name == preferences.getString(KEY_TILE_SIZE, null) } ?: TileSize.NORMAL
        set(value) {
            preferences.edit().putString(KEY_TILE_SIZE, value.name).apply()
        }

    var thumbnailsOnMobile: Boolean
        get() = preferences.getBoolean(KEY_THUMBS_MOBILE, false)
        set(value) {
            preferences.edit().putBoolean(KEY_THUMBS_MOBILE, value).apply()
        }

    var storagePrompted: Boolean
        get() = preferences.getBoolean(KEY_STORAGE_PROMPTED, false)
        set(value) {
            preferences.edit().putBoolean(KEY_STORAGE_PROMPTED, value).apply()
        }

    private companion object {
        const val KEY_AUTO_FOLDERS = "auto_system_folders"
        const val KEY_TILE_SIZE = "tile_size"
        const val KEY_THUMBS_MOBILE = "thumbnails_on_mobile"
        const val KEY_STORAGE_PROMPTED = "storage_prompted"
    }
}
