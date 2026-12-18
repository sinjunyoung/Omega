package com.sinjunyoung.omega.library

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameInfo
import com.sinjunyoung.omega.gamedb.Identification
import com.sinjunyoung.omega.gamedb.MatchKind
import com.sinjunyoung.omega.net.NetPaths
import com.sinjunyoung.omega.scraper.ScrapedGame
import org.json.JSONObject
import java.io.File

/**
 * What the scan found out about each game file (its system, what it was identified as), so a file not changed since is not
 * read again: /Omega/data/library.db, with the user's saves (in the app's own storage until storage access is given, then
 * moved with the saves by StorageMigration, like plays.db).
 *
 * Also what ScreenScraper said about each game (the scraped table), deleted with the game.
 *
 * Writes are kept in memory until [save], which writes them all in one transaction: one write per game on shared storage
 * would make a scan of thousands of new games crawl. [get] sees them before they are saved.
 */
class RomMetadataStore private constructor(val file: File) {
    private val db: SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(file, null)

    /** Written by [put], not yet saved; a null value is a row to delete. */
    private val pending = HashMap<String, Row?>()

    init {
        val version = db.version
        if (version < 1) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS roms (" +
                    "path TEXT PRIMARY KEY NOT NULL, " +
                    "row_version INTEGER NOT NULL, " +
                    "gamedb TEXT NOT NULL, " +
                    "size INTEGER NOT NULL, " +
                    "modified INTEGER NOT NULL, " +
                    "system TEXT NOT NULL, " +
                    "entry TEXT, " +
                    "code TEXT, " +
                    "match_kind TEXT, " +
                    "embedded TEXT, " +
                    "icon INTEGER NOT NULL DEFAULT 0, " +
                    "folder_titles INTEGER NOT NULL DEFAULT 0, " +
                    "game_id INTEGER, " +
                    "name TEXT, " +
                    "title TEXT, " +
                    "title_ko TEXT, " +
                    "region TEXT, " +
                    "thumb TEXT)",
            )
        }
        if (version < 2) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS scraped (" +
                    "path TEXT PRIMARY KEY NOT NULL, " +
                    "found INTEGER NOT NULL, " +
                    "scraped_at INTEGER NOT NULL, " +
                    "ss_id INTEGER, " +
                    "title TEXT, " +
                    "description TEXT, " +
                    "genre TEXT, " +
                    "developer TEXT, " +
                    "publisher TEXT, " +
                    "players TEXT, " +
                    "rating REAL, " +
                    "release_date TEXT)",
            )
        }
        if (version < SCHEMA) {
            db.version = SCHEMA
        }
    }

    @Synchronized
    fun get(rom: File, database: String? = null, verify: Boolean = true): RomEntry? {
        val row = if (pending.containsKey(rom.path)) pending[rom.path] else query("path = ?", arrayOf(rom.path)).firstOrNull()
        return row?.toEntry(rom, database, verify)
    }

    @Synchronized
    fun put(rom: RomEntry, database: String) {
        val identification = rom.identification ?: Identification()
        val info = identification.info
        pending[rom.file.path] = Row(
            path = rom.file.path,
            version = VERSION,
            database = database,
            size = rom.file.length(),
            modified = rom.file.lastModified(),
            system = rom.system.name,
            entry = rom.archiveEntry,
            code = identification.code,
            match = identification.match?.name,
            embedded = identification.embeddedTitle,
            icon = identification.hasIcon,
            folderTitles = FOLDER_TITLES,
            id = info?.id,
            name = info?.name,
            title = info?.title,
            titleKo = info?.titleKo,
            region = info?.region,
            thumb = info?.thumb,
        )
    }

    /** Forgets every game not in [paths]; written at the next [save]. */
    @Synchronized
    fun retainOnly(paths: Set<String>) {
        paths().filter { it !in paths }.forEach { pending[it] = null }
    }

    @Synchronized
    fun all(): List<RomEntry> = rows().mapNotNull { it.toEntry(RomFiles.of(it.path), null, verify = !NetPaths.isNetwork(it.path)) }

    /** The entries under [root] as last scanned, for a share that cannot be reached now. */
    @Synchronized
    fun under(root: String): List<RomEntry> {
        val prefix = "$root/"
        return rows().filter { it.path.startsWith(prefix) }.mapNotNull { it.toEntry(RomFiles.of(it.path), null, verify = false) }
    }

    @Synchronized
    fun save() {
        if (pending.isEmpty()) {
            return
        }
        transaction {
            for ((path, row) in pending) {
                if (row == null) {
                    db.delete("roms", "path = ?", arrayOf(path))
                    db.delete("scraped", "path = ?", arrayOf(path))
                } else {
                    db.insertWithOnConflict("roms", null, row.values(), SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
        }
        pending.clear()
    }

    /** What ScreenScraper said about [path], or null when it has not been asked. */
    @Synchronized
    fun scraped(path: String): ScrapedGame? =
        db.query("scraped", SCRAPED_COLUMNS, "path = ?", arrayOf(path), null, null, null).use { if (it.moveToFirst()) scrapedOf(it) else null }

    /** Every game ScreenScraper found, by path; the games it did not find are left out. */
    @Synchronized
    fun allScraped(): Map<String, ScrapedGame> {
        val games = HashMap<String, ScrapedGame>()
        db.query("scraped", SCRAPED_COLUMNS, "found = 1", null, null, null, null).use { cursor ->
            while (cursor.moveToNext()) {
                games[cursor.getString(0)] = scrapedOf(cursor)
            }
        }
        return games
    }

    /** The paths ScreenScraper has been asked about, with when: a game not here, or not found long ago, is asked again. */
    @Synchronized
    fun scrapedTimes(): Map<String, Pair<Boolean, Long>> {
        val times = HashMap<String, Pair<Boolean, Long>>()
        db.rawQuery("SELECT path, found, scraped_at FROM scraped", null).use { cursor ->
            while (cursor.moveToNext()) {
                times[cursor.getString(0)] = (cursor.getInt(1) != 0) to cursor.getLong(2)
            }
        }
        return times
    }

    /** Written at once: a scrape takes seconds a game, so one row each costs nothing next to it, and a stop loses nothing. */
    @Synchronized
    fun putScraped(path: String, game: ScrapedGame) {
        db.insertWithOnConflict(
            "scraped", null,
            ContentValues().apply {
                put("path", path)
                put("found", if (game.found) 1 else 0)
                put("scraped_at", game.scrapedAt)
                put("ss_id", game.ssId)
                put("title", game.title)
                put("description", game.description)
                put("genre", game.genre)
                put("developer", game.developer)
                put("publisher", game.publisher)
                put("players", game.players)
                put("rating", game.rating)
                put("release_date", game.releaseDate)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    /** Forgets the searches that found nothing, so the next scrape asks for those games again. */
    @Synchronized
    fun forgetNotFound() {
        db.delete("scraped", "found = 0", null)
    }

    /** Forgets what was scraped for [path], so it is asked again. */
    @Synchronized
    fun forgetScraped(path: String) {
        db.delete("scraped", "path = ?", arrayOf(path))
    }

    private fun scrapedOf(cursor: Cursor): ScrapedGame = ScrapedGame(
        found = cursor.getInt(1) != 0,
        scrapedAt = cursor.getLong(2),
        ssId = if (cursor.isNull(3)) null else cursor.getLong(3),
        title = cursor.getStringOrNull(4),
        description = cursor.getStringOrNull(5),
        genre = cursor.getStringOrNull(6),
        developer = cursor.getStringOrNull(7),
        publisher = cursor.getStringOrNull(8),
        players = cursor.getStringOrNull(9),
        rating = if (cursor.isNull(10)) null else cursor.getFloat(10),
        releaseDate = cursor.getStringOrNull(11),
    )

    private fun Cursor.getStringOrNull(index: Int): String? = if (isNull(index)) null else getString(index).takeIf { it.isNotEmpty() }

    @Synchronized
    private fun close() {
        db.close()
    }

    /** The saved rows with the unsaved writes over them. */
    private fun rows(): List<Row> {
        val rows = LinkedHashMap<String, Row>()
        query(null, null).forEach { rows[it.path] = it }
        for ((path, row) in pending) {
            if (row == null) rows.remove(path) else rows[path] = row
        }
        return rows.values.toList()
    }

    private fun paths(): Set<String> {
        val paths = HashSet<String>()
        db.rawQuery("SELECT path FROM roms", null).use { cursor ->
            while (cursor.moveToNext()) {
                paths += cursor.getString(0)
            }
        }
        for ((path, row) in pending) {
            if (row == null) paths.remove(path) else paths += path
        }
        return paths
    }

    private fun query(selection: String?, arguments: Array<String>?): List<Row> {
        val rows = ArrayList<Row>()
        db.query("roms", COLUMNS, selection, arguments, null, null, null).use { cursor ->
            while (cursor.moveToNext()) {
                rows += Row.of(cursor)
            }
        }
        return rows
    }

    private inline fun transaction(block: () -> Unit) {
        db.beginTransaction()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Carries the old library.json (in the app's own storage) over once, while the database is empty, then deletes it.
     * Its entries are only a cache: one that cannot be read is dropped and the game is read again at the next scan.
     */
    private fun importJson(json: File) {
        if (!json.isFile) {
            return
        }
        val empty = db.rawQuery("SELECT COUNT(*) FROM roms", null).use { it.moveToFirst() && it.getLong(0) == 0L }
        if (empty) {
            try {
                val started = System.currentTimeMillis()
                val entries = JSONObject(json.readText())
                var count = 0
                transaction {
                    for (path in entries.keys()) {
                        val row = entries.optJSONObject(path)?.let { Row.of(path, it) } ?: continue
                        db.insertWithOnConflict("roms", null, row.values(), SQLiteDatabase.CONFLICT_REPLACE)
                        count++
                    }
                }
                Log.i(TAG, "library.json carried over: $count games (${System.currentTimeMillis() - started} ms)")
            } catch (e: Exception) {
                Log.w(TAG, "library.json could not be carried over; games are read again at the next scan", e)
            }
        }
        json.delete()
        File(json.parentFile, "${json.name}.tmp").delete()
    }

    private data class Row(
        val path: String,
        val version: Int,
        val database: String,
        val size: Long,
        val modified: Long,
        val system: String,
        val entry: String?,
        val code: String?,
        val match: String?,
        val embedded: String?,
        val icon: Boolean,
        val folderTitles: Int,
        val id: Long?,
        val name: String?,
        val title: String?,
        val titleKo: String?,
        val region: String?,
        val thumb: String?,
    ) {
        fun toEntry(rom: File, database: String?, verify: Boolean): RomEntry? {
            if (database != null && this.database != database) {
                return null
            }
            if (version != VERSION || (verify && (size != rom.length() || modified != rom.lastModified()))) {
                return null
            }
            val gameSystem = GameSystem.entries.firstOrNull { it.name == system } ?: return null
            if (!gameSystem.identifiable && folderTitles != FOLDER_TITLES) {
                return null
            }
            val info = if (id != null && name != null && title != null) {
                GameInfo(id = id, name = name, title = title, titleKo = titleKo, region = region, thumb = thumb)
            } else {
                null
            }
            val identification = Identification(
                code = code,
                info = info,
                match = match?.let { runCatching { MatchKind.valueOf(it) }.getOrNull() },
                embeddedTitle = embedded,
                hasIcon = icon,
            )
            return RomEntry(rom, gameSystem, entry, identification)
        }

        fun values(): ContentValues = ContentValues().apply {
            put("path", path)
            put("row_version", version)
            put("gamedb", database)
            put("size", size)
            put("modified", modified)
            put("system", system)
            put("entry", entry)
            put("code", code)
            put("match_kind", match)
            put("embedded", embedded)
            put("icon", if (icon) 1 else 0)
            put("folder_titles", folderTitles)
            put("game_id", id)
            put("name", name)
            put("title", title)
            put("title_ko", titleKo)
            put("region", region)
            put("thumb", thumb)
        }

        companion object {
            fun of(cursor: Cursor): Row = Row(
                path = cursor.getString(0),
                version = cursor.getInt(1),
                database = cursor.getString(2),
                size = cursor.getLong(3),
                modified = cursor.getLong(4),
                system = cursor.getString(5),
                entry = cursor.text(6),
                code = cursor.text(7),
                match = cursor.text(8),
                embedded = cursor.text(9),
                icon = cursor.getInt(10) != 0,
                folderTitles = cursor.getInt(11),
                id = if (cursor.isNull(12)) null else cursor.getLong(12),
                name = cursor.text(13),
                title = cursor.text(14),
                titleKo = cursor.text(15),
                region = cursor.text(16),
                thumb = cursor.text(17),
            )

            /** An entry of the old library.json, where an empty string stood for none. */
            fun of(path: String, json: JSONObject): Row = Row(
                path = path,
                version = json.optInt("version"),
                database = json.optString("db"),
                size = json.optLong("size"),
                modified = json.optLong("modified"),
                system = json.optString("system"),
                entry = json.text("entry"),
                code = json.text("code"),
                match = json.text("match"),
                embedded = json.text("embedded"),
                icon = json.optBoolean("icon"),
                folderTitles = json.optInt("titles"),
                id = if (json.has("id")) json.getLong("id") else null,
                name = json.text("name"),
                title = json.text("title"),
                titleKo = json.text("ko"),
                region = json.text("region"),
                thumb = json.text("thumb"),
            )

            private fun Cursor.text(index: Int): String? = if (isNull(index)) null else getString(index).takeIf { it.isNotEmpty() }

            private fun JSONObject.text(key: String): String? = optString(key).takeIf { it.isNotEmpty() }
        }
    }

    companion object {
        private const val TAG = "OmegaLibrary"

        /** The database's tables; bumped when a table is added or changed (2: scraped). */
        private const val SCHEMA = 2

        /** Bumped when what is read from a game changes, so every game is read again. */
        private const val VERSION = 8

        /** Bumped when titles of folder games (EasyRPG, RGSS, PC-98) change how they are read, so only those entries are read again. */
        private const val FOLDER_TITLES = 1

        const val FILE = "library.db"
        private const val LEGACY_FILE = "library.json"

        private val SCRAPED_COLUMNS = arrayOf(
            "path", "found", "scraped_at", "ss_id", "title", "description", "genre", "developer", "publisher", "players", "rating",
            "release_date",
        )

        private val COLUMNS = arrayOf(
            "path", "row_version", "gamedb", "size", "modified", "system", "entry", "code", "match_kind", "embedded",
            "icon", "folder_titles", "game_id", "name", "title", "title_ko", "region", "thumb",
        )

        @Volatile
        private var instance: RomMetadataStore? = null

        /**
         * One connection for the app: the scan and the thumbnail worker use the same file. Another data folder (the user data
         * moved to /Omega) opens the file there instead.
         */
        fun get(paths: AppPaths): RomMetadataStore = synchronized(this) {
            val file = File(paths.data, FILE)
            instance?.takeIf { it.file == file } ?: run {
                instance?.close()
                paths.data.mkdirs()
                RomMetadataStore(file).also {
                    it.importJson(File(paths.root, LEGACY_FILE))
                    instance = it
                }
            }
        }
    }
}
