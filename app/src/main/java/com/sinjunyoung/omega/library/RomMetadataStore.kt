package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.gamedb.GameInfo
import com.sinjunyoung.omega.gamedb.Identification
import org.json.JSONObject
import java.io.File

class RomMetadataStore(directory: File) {
    private val file = File(directory, "library.json")
    private val entries: JSONObject = load()

    fun get(rom: File): CachedInfo? {
        val entry = entries.optJSONObject(rom.name) ?: return null
        if (entry.optInt("version") != VERSION || entry.optLong("size") != rom.length() || entry.optLong("modified") != rom.lastModified()) {
            return null
        }
        val code = entry.optString("code").takeIf { it.isNotEmpty() }
        val info = if (entry.has("title")) {
            GameInfo(
                title = entry.getString("title"),
                localTitle = entry.optString("local").takeIf { it.isNotEmpty() },
                region = entry.optString("region").takeIf { it.isNotEmpty() },
            )
        } else {
            null
        }
        return CachedInfo(Identification(code, info))
    }

    fun put(rom: File, identification: Identification) {
        val info = identification.info
        val entry = JSONObject()
            .put("version", VERSION)
            .put("size", rom.length())
            .put("modified", rom.lastModified())
            .put("code", identification.code ?: "")
        if (info != null) {
            entry.put("title", info.title)
            entry.put("local", info.localTitle ?: "")
            entry.put("region", info.region ?: "")
        }
        entries.put(rom.name, entry)
    }

    fun retainOnly(names: Set<String>) {
        entries.keys().asSequence().toList().filter { it !in names }.forEach { entries.remove(it) }
    }

    fun save() {
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(entries.toString())
        temp.renameTo(file)
    }

    private fun load(): JSONObject = try {
        if (file.isFile) JSONObject(file.readText()) else JSONObject()
    } catch (e: Exception) {
        JSONObject()
    }

    data class CachedInfo(val identification: Identification)

    private companion object {
        const val VERSION = 3
    }
}
