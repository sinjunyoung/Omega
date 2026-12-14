package com.sinjunyoung.omega.home

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class HomeLayoutStore(directory: File, private val romsDirectory: File) {
    private val file = File(directory, "home.json")

    fun load(): HomeLayout = try {
        if (!file.isFile) {
            HomeLayout()
        } else {
            val json = JSONObject(file.readText())
            val array = json.getJSONArray("items")
            val layout = HomeLayout((0 until array.length()).mapNotNull { parse(array.getJSONObject(it)) })
            if (json.optInt("version", 1) < VERSION) layout.sortedByName() else layout
        }
    } catch (e: Exception) {
        HomeLayout()
    }

    fun save(layout: HomeLayout) {
        val array = JSONArray()
        layout.items.forEach { array.put(serialize(it)) }
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(JSONObject().put("version", VERSION).put("items", array).toString())
        temp.renameTo(file)
    }

    private fun parse(json: JSONObject): HomeItem? = when (json.getString("type")) {
        "collection" -> CollectionKind.ofId(json.getString("kind"))?.let { HomeItem.Collection(it) }
        "custom-collection" -> HomeItem.CustomCollectionItem(json.getString("id"))
        "folder" -> {
            val games = json.getJSONArray("games")
            HomeItem.Folder(
                id = json.getString("id"),
                name = json.getString("name"),
                games = (0 until games.length()).map { migrate(games.getString(it)) },
                system = json.optString("system").takeIf { it.isNotEmpty() },
            )
        }
        else -> HomeItem.Game(migrate(json.getString("rom")))
    }

    private fun migrate(rom: String): String = if (rom.contains('/')) rom else File(romsDirectory, rom).path

    private fun serialize(item: HomeItem): JSONObject = when (item) {
        is HomeItem.Game -> JSONObject().put("type", "game").put("rom", item.rom)
        is HomeItem.Folder -> JSONObject()
            .put("type", "folder")
            .put("id", item.id)
            .put("name", item.name)
            .put("games", JSONArray(item.games))
            .put("system", item.system ?: "")
        is HomeItem.Collection -> JSONObject().put("type", "collection").put("kind", item.kind.id)
        is HomeItem.CustomCollectionItem -> JSONObject().put("type", "custom-collection").put("id", item.id)
    }

    private companion object {
        const val VERSION = 2
    }
}
