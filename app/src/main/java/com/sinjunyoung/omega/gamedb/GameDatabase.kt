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
        database.rawQuery(
            "SELECT kind FROM game_ids WHERE system = ? AND ((kind = 'id' AND value = ?) OR (kind = 'bios' AND value = ?)) LIMIT 1",
            arrayOf(GameSystem.ARCADE.name, name.uppercase(), name.lowercase()),
        ).use { cursor ->
            if (!cursor.moveToFirst()) {
                return null
            }
            return if (cursor.getString(0) == "bios") ArcadeKind.BIOS else ArcadeKind.GAME
        }
    }

    fun arcadeBoard(romset: String): String? {
        val name = romset.trim().uppercase()
        if (name.isEmpty()) {
            return null
        }
        database.rawQuery(
            "SELECT extra FROM game_ids WHERE system = ? AND kind = 'board' AND value = ? LIMIT 1",
            arrayOf(GameSystem.ARCADE.name, name),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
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
        val sql = "SELECT g.id, g.name, g.title, g.title_ko, g.region, g.thumb FROM $table i JOIN games g ON g.id = i.game_id " +
            "WHERE i.system IN (${systems.joinToString(",") { "?" }}) AND $condition " +
            "ORDER BY $extraOrder (g.region = ?) DESC, g.priority DESC, g.id ASC LIMIT 1"
        val allArgs = systems + args + orderArgs + arrayOf(regionHint ?: "")
        return database.rawQuery(sql, allArgs).use(::readGame)
    }

    private fun readGame(cursor: Cursor): GameInfo? {
        if (!cursor.moveToFirst()) {
            return null
        }
        return GameInfo(
            id = cursor.getLong(0),
            name = cursor.getString(1),
            title = cursor.getString(2),
            titleKo = cursor.getString(3),
            region = cursor.getString(4),
            thumb = cursor.getString(5),
        )
    }

    private fun familyOf(system: GameSystem): Array<String> = when (system) {
        GameSystem.GB, GameSystem.GBC -> arrayOf(GameSystem.GB.name, GameSystem.GBC.name)
        else -> arrayOf(system.name)
    }

    companion object {
        private const val ASSET = "gamedb.sqlite"
        private const val VERSION_ASSET = "gamedb.version"
        private const val MIN_PREFIX = 6
        private const val PREFIX_END = "\uFFFF"

        @Volatile
        private var instance: GameDatabase? = null

        fun get(context: Context): GameDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context.applicationContext).also { instance = it }
            }

        private fun open(context: Context): GameDatabase {
            val directory = File(context.filesDir, "gamedb").apply { mkdirs() }
            val length = context.assets.openFd(ASSET).use { it.length }
            val version = context.assets.open(VERSION_ASSET).bufferedReader().use { it.readText().trim() }
            val target = File(directory, "gamedb-$version.sqlite")
            if (!target.isFile || target.length() != length) {
                directory.listFiles()?.forEach { it.delete() }
                val temp = File(directory, "${target.name}.tmp")
                context.assets.open(ASSET).use { input -> temp.outputStream().use { input.copyTo(it) } }
                temp.renameTo(target)
            }
            return GameDatabase(SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY), version)
        }
    }
}
