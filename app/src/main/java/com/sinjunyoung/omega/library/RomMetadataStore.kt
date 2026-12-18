package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameInfo
import com.sinjunyoung.omega.gamedb.Identification
import com.sinjunyoung.omega.gamedb.MatchKind
import com.sinjunyoung.omega.net.NetPaths
import org.json.JSONObject
import java.io.File

class RomMetadataStore(directory: File) {
    private val file = File(directory, "library.json")
    private val entries: JSONObject = load()

    @Synchronized
    fun get(rom: File, database: String? = null, verify: Boolean = true): RomEntry? {
        val entry = entries.optJSONObject(rom.path) ?: return null
        if (database != null && entry.optString("db") != database) {
            return null
        }
        if (entry.optInt("version") != VERSION || (verify && (entry.optLong("size") != rom.length() || entry.optLong("modified") != rom.lastModified()))) {
            return null
        }
        val system = GameSystem.entries.firstOrNull { it.name == entry.optString("system") } ?: return null
        if (!system.identifiable && entry.optInt("titles") != FOLDER_TITLES) {
            return null
        }
        val info = if (entry.has("id")) {
            GameInfo(
                id = entry.getLong("id"),
                name = entry.getString("name"),
                title = entry.getString("title"),
                titleKo = entry.optString("ko").takeIf { it.isNotEmpty() },
                region = entry.optString("region").takeIf { it.isNotEmpty() },
                thumb = entry.optString("thumb").takeIf { it.isNotEmpty() },
            )
        } else {
            null
        }
        val identification = Identification(
            code = entry.optString("code").takeIf { it.isNotEmpty() },
            info = info,
            match = entry.optString("match").takeIf { it.isNotEmpty() }?.let { runCatching { MatchKind.valueOf(it) }.getOrNull() },
            embeddedTitle = entry.optString("embedded").takeIf { it.isNotEmpty() },
            hasIcon = entry.optBoolean("icon"),
        )
        return RomEntry(rom, system, entry.optString("entry").takeIf { it.isNotEmpty() }, identification)
    }

    @Synchronized
    fun put(rom: RomEntry, database: String) {
        val identification = rom.identification ?: Identification()
        val entry = JSONObject()
            .put("version", VERSION)
            .put("db", database)
            .put("size", rom.file.length())
            .put("modified", rom.file.lastModified())
            .put("system", rom.system.name)
            .put("entry", rom.archiveEntry ?: "")
            .put("code", identification.code ?: "")
            .put("match", identification.match?.name ?: "")
            .put("embedded", identification.embeddedTitle ?: "")
            .put("icon", identification.hasIcon)
            .put("titles", FOLDER_TITLES)
        identification.info?.let { info ->
            entry.put("id", info.id)
                .put("name", info.name)
                .put("title", info.title)
                .put("ko", info.titleKo ?: "")
                .put("region", info.region ?: "")
                .put("thumb", info.thumb ?: "")
        }
        entries.put(rom.file.path, entry)
    }

    @Synchronized
    fun retainOnly(paths: Set<String>) {
        entries.keys().asSequence().toList().filter { it !in paths }.forEach { entries.remove(it) }
    }

    @Synchronized
    fun all(): List<RomEntry> = entries.keys().asSequence().toList().mapNotNull { get(RomFiles.of(it), verify = !NetPaths.isNetwork(it)) }

    /** The entries under [root] as last scanned, for a share that cannot be reached now. */
    @Synchronized
    fun under(root: String): List<RomEntry> =
        entries.keys().asSequence().toList().filter { it.startsWith("$root/") }.mapNotNull { get(RomFiles.of(it), verify = false) }

    @Synchronized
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

    private companion object {
        const val VERSION = 6

        /** Bumped when titles of folder games (EasyRPG, RGSS, PC-98) change how they are read, so only those entries are read again. */
        const val FOLDER_TITLES = 1
    }
}
