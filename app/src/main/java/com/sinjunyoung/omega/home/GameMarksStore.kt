package com.sinjunyoung.omega.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class CustomCollection(val id: String, val name: String, val games: List<String> = emptyList())

data class GameMarks(
    val favorites: List<String> = emptyList(),
    val history: List<String> = emptyList(),
    val titles: Map<String, String> = emptyMap(),
    val collections: List<CustomCollection> = emptyList(),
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

    fun forget(rom: String): GameMarks = copy(
        favorites = favorites - rom,
        history = history - rom,
        titles = titles - rom,
        collections = collections.map { it.copy(games = it.games - rom) },
    )

    fun collection(id: String): CustomCollection? = collections.firstOrNull { it.id == id }

    fun addCollection(id: String, name: String): GameMarks = copy(collections = collections + CustomCollection(id, name))

    fun renameCollection(id: String, name: String): GameMarks = updateCollection(id) { it.copy(name = name) }

    fun deleteCollection(id: String): GameMarks = copy(collections = collections.filter { it.id != id })

    fun addToCollection(id: String, rom: String): GameMarks =
        updateCollection(id) { if (rom in it.games) it else it.copy(games = it.games + rom) }

    fun removeFromCollection(id: String, rom: String): GameMarks = updateCollection(id) { it.copy(games = it.games - rom) }

    fun moveInCollection(id: String, rom: String, index: Int): GameMarks = updateCollection(id) { collection ->
        if (rom !in collection.games) {
            collection
        } else {
            val list = collection.games.toMutableList()
            list.remove(rom)
            list.add(index.coerceIn(0, list.size), rom)
            collection.copy(games = list)
        }
    }

    private fun updateCollection(id: String, change: (CustomCollection) -> CustomCollection): GameMarks =
        copy(collections = collections.map { if (it.id == id) change(it) else it })

    fun games(kind: CollectionKind): List<String> = when (kind) {
        CollectionKind.FAVORITES -> favorites
        CollectionKind.HISTORY -> history
        CollectionKind.ALL -> emptyList()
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
                collections = json.optJSONArray("collections").objects().map { collection ->
                    CustomCollection(
                        id = collection.getString("id"),
                        name = collection.getString("name"),
                        games = collection.optJSONArray("games").strings(),
                    )
                },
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
            .put(
                "collections",
                JSONArray(
                    marks.collections.map { collection ->
                        JSONObject().put("id", collection.id).put("name", collection.name).put("games", JSONArray(collection.games))
                    },
                ),
            )
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.toString())
        temp.renameTo(file)
    }

    private fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else (0 until length()).map { getString(it) }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
}
