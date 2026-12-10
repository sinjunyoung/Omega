package com.sinjunyoung.omega.gamedb

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.sinjunyoung.omega.core.GameSystem
import java.io.File

class GameDatabase private constructor(private val database: SQLiteDatabase) {
    fun findByCode(system: GameSystem, code: String): GameInfo? {
        val systems = familyOf(system)
        return query("code = ? AND system IN (${placeholders(systems)})", arrayOf(code) + systems)
    }

    fun findByCrc(system: GameSystem, crc32: Long): GameInfo? {
        val systems = familyOf(system)
        return query("crc32 = ? AND system IN (${placeholders(systems)})", arrayOf(crc32.toString()) + systems)
    }

    private fun placeholders(values: Array<String>): String = values.joinToString(",") { "?" }

    private fun query(where: String, args: Array<String>): GameInfo? =
        database.rawQuery(
            "SELECT title, title_local, region FROM games WHERE $where ORDER BY priority DESC LIMIT 1",
            args,
        ).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                GameInfo(
                    title = cursor.getString(0),
                    localTitle = cursor.getString(1),
                    region = cursor.getString(2),
                )
            }
        }

    private fun familyOf(system: GameSystem): Array<String> = when (system) {
        GameSystem.GB, GameSystem.GBC -> arrayOf(GameSystem.GB.name, GameSystem.GBC.name)
        else -> arrayOf(system.name)
    }

    companion object {
        private const val ASSET = "gamedb.sqlite"

        @Volatile
        private var instance: GameDatabase? = null

        fun get(context: Context): GameDatabase =
            instance ?: synchronized(this) {
                instance ?: open(context.applicationContext).also { instance = it }
            }

        private fun open(context: Context): GameDatabase {
            val directory = File(context.filesDir, "gamedb").apply { mkdirs() }
            val length = context.assets.openFd(ASSET).use { it.length }
            val target = File(directory, "gamedb-$length.sqlite")
            if (!target.isFile || target.length() != length) {
                directory.listFiles()?.forEach { it.delete() }
                val temp = File(directory, "${target.name}.tmp")
                context.assets.open(ASSET).use { input -> temp.outputStream().use { input.copyTo(it) } }
                temp.renameTo(target)
            }
            return GameDatabase(SQLiteDatabase.openDatabase(target.path, null, SQLiteDatabase.OPEN_READONLY))
        }
    }
}
