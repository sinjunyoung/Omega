package com.sinjunyoung.omega.gamedb

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.sinjunyoung.omega.core.GameSystem
import java.io.File

class GameDatabase private constructor(private val database: SQLiteDatabase, val version: String) {
    fun findById(system: GameSystem, value: String, regionHint: String?): GameInfo? {
        val key = NameKey.idKey(value)
        if (key.isEmpty()) {
            return null
        }
        return lookup("game_ids", "i.kind = 'id' AND i.value = ?", system, arrayOf(key), "", regionHint)
    }

    fun findByHeader(system: GameSystem, header: String, version: String, regionHint: String?): GameInfo? {
        if (header.isEmpty()) {
            return null
        }
        return lookup("game_ids", "i.kind = 'header' AND i.value = ?", system, arrayOf(header), "(i.extra = ?) DESC,", regionHint, arrayOf(version))
    }

    fun arcadeKind(romset: String): ArcadeKind? {
        val name = romset.trim()
        if (name.isEmpty()) {
            return null
        }
        read { db ->
            db.rawQuery(
                "SELECT kind FROM game_ids WHERE system = ? AND ((kind = 'id' AND value = ?) OR (kind = 'bios' AND value = ?)) LIMIT 1",
                arrayOf(GameSystem.ARCADE.name, name.uppercase(), name.lowercase()),
            ).use { cursor ->
                if (!cursor.moveToFirst()) {
                    return null
                }
                return if (cursor.getString(0) == "bios") ArcadeKind.BIOS else ArcadeKind.GAME
            }
        }
    }

    fun romsetSystem(romset: String): GameSystem? {
        val name = romset.trim().uppercase()
        if (name.isEmpty()) {
            return null
        }
        read { db ->
            db.rawQuery(
                "SELECT system FROM game_ids WHERE system IN (?, ?) AND kind = 'id' AND value = ? LIMIT 1",
                arrayOf(GameSystem.NAOMI.name, GameSystem.NAOMI2.name, name),
            ).use { cursor ->
                return if (cursor.moveToFirst()) GameSystem.entries.firstOrNull { it.name == cursor.getString(0) } else null
            }
        }
    }

    fun arcadeBoard(romset: String): String? {
        val name = romset.trim().uppercase()
        if (name.isEmpty()) {
            return null
        }
        read { db ->
            db.rawQuery(
                "SELECT extra FROM game_ids WHERE system = ? AND kind = 'board' AND value = ? LIMIT 1",
                arrayOf(GameSystem.ARCADE.name, name),
            ).use { cursor ->
                return if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }
    }

    fun findByName(system: GameSystem, text: String, regionHint: String?): GameInfo? {
        val key = NameKey.of(text)
        if (key.length < 2) {
            return null
        }
        return lookup("game_names", "i.key = ?", system, arrayOf(key), "", regionHint)
    }

    fun findBySimilarName(system: GameSystem, text: String, regionHint: String?): GameInfo? {
        val keys = NameKey.variants(text).filter { it.length >= 2 }.distinct()
        for (key in keys) {
            lookup("game_names", "i.key = ?", system, arrayOf(key), "", regionHint)?.let { return it }
        }
        for (key in keys.filter { it.length >= MIN_PREFIX }) {
            lookup("game_names", "i.key > ? AND i.key < ?", system, arrayOf(key, key + PREFIX_END), "length(i.key) ASC,", regionHint)?.let { return it }
        }
        for (main in NameKey.mainTitles(text).filter { it.length >= MIN_PREFIX }) {
            lookup("game_names", "i.key = ?", system, arrayOf(main), "", regionHint)?.let { return it }
        }
        return null
    }

    private fun lookup(
        table: String,
        condition: String,
        system: GameSystem,
        args: Array<String>,
        extraOrder: String,
        regionHint: String?,
        orderArgs: Array<String> = emptyArray(),
    ): GameInfo? {
        val systems = familyOf(system)
        val sql = "SELECT g.id, g.name, g.title_ko, g.region, CASE WHEN g.thumb = '' THEN g.name ELSE g.thumb END FROM $table i JOIN games g ON g.id = i.game_id " +
            "WHERE i.system IN (${systems.joinToString(",") { "?" }}) AND $condition " +
            "ORDER BY $extraOrder (g.region = ?) DESC, g.priority DESC, g.id ASC LIMIT 1"
        val allArgs = systems + args + orderArgs + arrayOf(regionHint ?: "")
        return read { db -> db.rawQuery(sql, allArgs).use(::readGame) }
    }

    private fun readGame(cursor: Cursor): GameInfo? {
        if (!cursor.moveToFirst()) {
            return null
        }
        val name = cursor.getString(1)
        return GameInfo(
            id = cursor.getLong(0),
            name = name,
            title = Titles.base(name),
            titleKo = cursor.getString(2),
            region = cursor.getString(3),
            thumb = cursor.getString(4),
        )
    }

    fun details(gameId: Long): GameDetails {
        return read { db ->
            val id = arrayOf(gameId.toString())
            val year = db.rawQuery("SELECT year FROM games WHERE id = ?", id).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0) else null
            }
            val developers = ArrayList<String>()
            val publishers = ArrayList<String>()
            db.rawQuery(
                "SELECT r.code, c.name FROM game_companies gc JOIN company_roles r ON r.id = gc.role_id JOIN companies c ON c.id = gc.company_id " +
                    "WHERE gc.game_id = ? ORDER BY gc.role_id, gc.company_id",
                id,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    when (cursor.getString(0)) {
                        "developer" -> developers += cursor.getString(1)
                        "publisher" -> publishers += cursor.getString(1)
                    }
                }
            }
            val genres = ArrayList<String>()
            db.rawQuery(
                "SELECT g.name_ko FROM game_genres gg JOIN genres g ON g.id = gg.genre_id WHERE gg.game_id = ? ORDER BY g.sort",
                id,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    genres += cursor.getString(0)
                }
            }
            GameDetails(year, developers, publishers, genres)
        }
    }

    private fun familyOf(system: GameSystem): Array<String> = when (system) {
        GameSystem.GB, GameSystem.GBC -> arrayOf(GameSystem.GB.name, GameSystem.GBC.name)
        GameSystem.WS, GameSystem.WSC -> arrayOf(GameSystem.WS.name, GameSystem.WSC.name)
        GameSystem.NGP, GameSystem.NGPC -> arrayOf(GameSystem.NGP.name, GameSystem.NGPC.name)
        else -> arrayOf(system.name)
    }

    val isEmpty: Boolean get() = version == EMPTY_VERSION

    /**
     * Runs [block] on this database while holding it open. An instance replaced by [Companion.install] is closed; whoever
     * still holds it (a scan that started before the update) reads the installed one instead of failing.
     */
    private inline fun <T> read(block: (SQLiteDatabase) -> T): T {
        val held = acquire()
        try {
            return block(held)
        } finally {
            held.releaseReference()
        }
    }

    private fun acquire(): SQLiteDatabase {
        var candidate = this
        while (true) {
            try {
                candidate.database.acquireReference()
                return candidate.database
            } catch (e: IllegalStateException) {
                val current = instance
                if (current == null || current === candidate) {
                    throw e
                }
                candidate = current
            }
        }
    }

    companion object {
        const val EMPTY_VERSION = "empty"
        private const val SCHEMA_ASSET = "gamedb.schema.sql"
        private const val DIRECTORY = "gamedb"
        private const val CURRENT = "current"
        private const val MIN_PREFIX = 6
        private const val PREFIX_END = "\uFFFF"

        @Volatile
        private var instance: GameDatabase? = null

        fun get(context: Context): GameDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context.applicationContext).also { instance = it }
            }

        fun installedVersion(context: Context): String? = installedFile(context.applicationContext)?.let(::versionOf)

        fun install(context: Context, source: File, version: String) {
            val directory = directory(context)
            synchronized(this) {
                val target = File(directory, fileName(version))
                if (!source.renameTo(target)) {
                    source.copyTo(target, overwrite = true)
                    source.delete()
                }
                File(directory, CURRENT).writeText(version)
                directory.listFiles()?.filter { it.name != target.name && it.name != CURRENT && !it.name.endsWith(".part") }?.forEach { it.delete() }
                val previous = instance
                instance = GameDatabase(SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY), version)
                // Closed now (each update left one open before); a read in progress keeps it open until it ends, a later one
                // on the old instance reads the new one
                previous?.database?.close()
            }
        }

        fun directory(context: Context): File = File(context.applicationContext.filesDir, DIRECTORY).apply { mkdirs() }

        private fun open(context: Context): GameDatabase {
            val installed = installedFile(context)
            if (installed != null) {
                return GameDatabase(SQLiteDatabase.openDatabase(installed.path, null, SQLiteDatabase.OPEN_READONLY), versionOf(installed))
            }
            val empty = SQLiteDatabase.create(null)
            val schema = context.assets.open(SCHEMA_ASSET).bufferedReader().use { it.readText() }
            schema.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach(empty::execSQL)
            return GameDatabase(empty, EMPTY_VERSION)
        }

        private fun installedFile(context: Context): File? {
            val directory = directory(context)
            val current = File(directory, CURRENT).takeIf { it.isFile }?.readText()?.trim()
            current?.let { File(directory, fileName(it)) }?.takeIf { it.isFile }?.let { return it }
            return directory.listFiles()
                ?.filter { it.isFile && it.name.startsWith(PREFIX) && it.name.endsWith(SUFFIX) }
                ?.maxByOrNull { it.lastModified() }
        }

        private fun fileName(version: String): String = "$PREFIX$version$SUFFIX"

        private fun versionOf(file: File): String = file.name.removePrefix(PREFIX).removeSuffix(SUFFIX)

        const val SCHEMA = 4
        private const val PREFIX = "gamedb$SCHEMA-"
        private const val SUFFIX = ".sqlite"
    }
}
