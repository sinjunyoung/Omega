package com.sinjunyoung.omega.library

import android.content.Context
import org.json.JSONArray

class RomSources(context: Context) {
    private val preferences = context.getSharedPreferences("omega_library", Context.MODE_PRIVATE)

    fun folders(): List<String> = read(KEY_FOLDERS)

    fun addFolder(path: String) {
        val current = folders()
        if (current.none { it == path }) {
            write(KEY_FOLDERS, current + path)
        }
    }

    fun removeFolder(path: String) = write(KEY_FOLDERS, folders().filter { it != path })

    fun hidden(): Set<String> = read(KEY_HIDDEN).toSet()

    fun hide(path: String) = write(KEY_HIDDEN, (hidden() + path).toList())

    fun unhide(paths: Collection<String>) = write(KEY_HIDDEN, (hidden() - paths.toSet()).toList())

    private fun read(key: String): List<String> = try {
        val array = JSONArray(preferences.getString(key, "[]"))
        (0 until array.length()).map { array.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun write(key: String, values: List<String>) {
        preferences.edit().putString(key, JSONArray(values).toString()).apply()
    }

    private companion object {
        const val KEY_FOLDERS = "folders"
        const val KEY_HIDDEN = "hidden"
    }
}
