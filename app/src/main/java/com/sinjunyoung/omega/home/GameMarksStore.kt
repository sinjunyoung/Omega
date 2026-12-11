package com.sinjunyoung.omega.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class GameMarks(
    val favorites: List<String> = emptyList(),
    val history: List<String> = emptyList(),
    val titles: Map<String, String> = emptyMap(),
) {
    fun isFavorite(rom: String): Boolean = rom in favorites

    fun toggleFavorite(rom: String): GameMarks = if (rom in favorites) copy(favorites = favorites - rom) else copy(favorites = favorites + rom)

    fun addFavorite(rom: String): GameMarks = if (rom in favorites) this else copy(favorites = favorites + rom)

    fun moveFavorite(rom: String, index: Int): GameMarks {
        if (rom !in favorites) {
            return this
        }
        val list = favorites.toMutableList()
        list.remove(rom)
        list.add(index.coerceIn(0, list.size), rom)
        return copy(favorites = list)
    }

    fun played(rom: String): GameMarks = copy(history = (listOf(rom) + (history - rom)).take(HISTORY_SIZE))

    fun removeHistory(rom: String): GameMarks = copy(history = history - rom)

    fun retitle(rom: String, title: String?): GameMarks = copy(titles = if (title.isNullOrBlank()) titles - rom else titles + (rom to title.trim()))

    fun forget(rom: String): GameMarks = copy(favorites = favorites - rom, history = history - rom, titles = titles - rom)

    fun games(kind: CollectionKind): List<String> = when (kind) {
        CollectionKind.FAVORITES -> favorites
        CollectionKind.HISTORY -> history
    }

    companion object {
        const val HISTORY_SIZE = 20
    }
}

class GameMarksStore(directory: File) {
    private val file = File(directory, "marks.json")

    fun load(): GameMarks = try {
        if (!file.isFile) {
            GameMarks()
        } else {
            val json = JSONObject(file.readText())
            val titles = json.optJSONObject("titles")
            GameMarks(
                favorites = json.optJSONArray("favorites").strings(),
                history = json.optJSONArray("history").strings(),
                titles = titles?.keys()?.asSequence()?.associateWith { titles.getString(it) }.orEmpty(),
            )
        }
    } catch (e: Exception) {
        GameMarks()
    }

    fun save(marks: GameMarks) {
        val json = JSONObject()
            .put("favorites", JSONArray(marks.favorites))
            .put("history", JSONArray(marks.history))
            .put("titles", JSONObject(marks.titles))
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.toString())
        temp.renameTo(file)
    }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }
}
