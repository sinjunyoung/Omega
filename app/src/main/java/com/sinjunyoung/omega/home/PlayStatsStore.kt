package com.sinjunyoung.omega.home

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * How a game has been played: [playCount] launches, the last at [lastPlayed] (epoch ms), [playTime] ms of play in all.
 * [lastPlayed] is negative for games carried over from the old history list, whose times weren't kept: their order only.
 */
data class PlayStat(
    val rom: String,
    val playCount: Int,
    val lastPlayed: Long,
    val playTime: Long,
    /** Removed from the history list by the user; shown again when played again. */
    val hidden: Boolean,
) {
    val played: Boolean get() = lastPlayed != 0L

    /** A real time to show; the carried-over games have none. */
    val lastPlayedTime: Long? get() = lastPlayed.takeIf { it > 0L }
}

/**
 * Play counts, last played times and play times, in their own database: /Omega/data/plays.db, with the user's saves (in
 * the app's own storage until storage access is given, then moved with the saves by StorageMigration). The history list
 * (CollectionKind.HISTORY and ES-DE's auto-lastplayed) is the played games by last played time.
 *
 * One object for the app whose connection follows the data folder, like RomMetadataStore: the home screen and the game
 * screen keep the object they got, and after the data folder changed the next call uses the file there.
 */
class PlayStatsStore private constructor() {
    /** The file the next connection opens; changed by [Companion.get] and [Companion.moving]. */
    private var target: File? = null

    private var connection: SQLiteDatabase? = null

    /** The open connection, opened at [target] the first time it is needed; callers hold this object's lock. */
    private val db: SQLiteDatabase
        get() {
            connection?.let { return it }
            val file = checkNotNull(target)
            file.parentFile?.mkdirs()
            val opened = SQLiteDatabase.openOrCreateDatabase(file, null)
            try {
                createTables(opened)
            } catch (e: Exception) {
                opened.close()
                throw e
            }
            connection = opened
            return opened
        }

    private fun createTables(db: SQLiteDatabase) {
        if (db.version < VERSION) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS plays (" +
                    "rom TEXT PRIMARY KEY NOT NULL, " +
                    "play_count INTEGER NOT NULL DEFAULT 0, " +
                    "last_played INTEGER NOT NULL DEFAULT 0, " +
                    "play_time INTEGER NOT NULL DEFAULT 0, " +
                    "hidden INTEGER NOT NULL DEFAULT 0)",
            )
            db.version = VERSION
        }
    }

    /**
     * Runs [block] on the plays.db thread, not the caller's: a write from the main thread (a launch, play time) waits for no
     * file, and a failure is logged. One thread, so the writes land in order and an [io] read after them sees them.
     */
    fun later(block: suspend PlayStatsStore.() -> Unit) {
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "plays.db: ${e.message}", e)
            }
        }
    }

    /** Runs [block] on the plays.db thread, after the writes [later] has queued; its exception goes to the caller. */
    suspend fun <T> io(block: PlayStatsStore.() -> T): T = withContext(thread) { block() }

    /** A launch: one more play, played now, back in the history list. */
    @Synchronized
    fun started(rom: String, now: Long = System.currentTimeMillis()) {
        db.execSQL("INSERT OR IGNORE INTO plays (rom) VALUES (?)", arrayOf(rom))
        db.execSQL("UPDATE plays SET play_count = play_count + 1, last_played = ?, hidden = 0 WHERE rom = ?", arrayOf<Any>(now, rom))
    }

    /** Adds [millis] of play to [rom]. */
    @Synchronized
    fun addTime(rom: String, millis: Long) {
        if (millis <= 0L) {
            return
        }
        db.execSQL("INSERT OR IGNORE INTO plays (rom) VALUES (?)", arrayOf(rom))
        db.execSQL("UPDATE plays SET play_time = play_time + ? WHERE rom = ?", arrayOf<Any>(millis, rom))
    }

    /** Takes [rom] out of the history list; its counts stay. */
    @Synchronized
    fun hide(rom: String) {
        db.execSQL("UPDATE plays SET hidden = 1 WHERE rom = ?", arrayOf(rom))
    }

    /** Forgets everything about [rom] (the game was removed). */
    @Synchronized
    fun forget(rom: String) {
        db.delete("plays", "rom = ?", arrayOf(rom))
    }

    private fun closeConnection() {
        connection?.close()
        connection = null
    }

    @Synchronized
    fun all(): Map<String, PlayStat> {
        val stats = HashMap<String, PlayStat>()
        db.rawQuery("SELECT rom, play_count, last_played, play_time, hidden FROM plays", null).use { cursor ->
            while (cursor.moveToNext()) {
                val stat = PlayStat(cursor.getString(0), cursor.getInt(1), cursor.getLong(2), cursor.getLong(3), cursor.getInt(4) != 0)
                stats[stat.rom] = stat
            }
        }
        return stats
    }

    /** The history list: played games not hidden, last played first. */
    @Synchronized
    fun history(limit: Int): List<String> {
        val roms = ArrayList<String>()
        db.rawQuery("SELECT rom FROM plays WHERE last_played != 0 AND hidden = 0 ORDER BY last_played DESC LIMIT ?", arrayOf(limit.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                roms += cursor.getString(0)
            }
        }
        return roms
    }

    /**
     * Carries the old history list (marks.json, most recent first) over once, while the database is empty: the order is kept
     * with negative times, as the real ones weren't recorded; counts and play times start at 0.
     */
    @Synchronized
    fun importHistory(history: List<String>) {
        if (history.isEmpty()) {
            return
        }
        val empty = db.rawQuery("SELECT COUNT(*) FROM plays", null).use { it.moveToFirst() && it.getLong(0) == 0L }
        if (!empty) {
            return
        }
        db.beginTransaction()
        try {
            history.forEachIndexed { index, rom ->
                db.insertWithOnConflict(
                    "plays", null,
                    ContentValues().apply {
                        put("rom", rom)
                        put("last_played", -(index + 1).toLong())
                    },
                    SQLiteDatabase.CONFLICT_IGNORE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val TAG = "OmegaPlays"
        private const val VERSION = 1
        const val FILE = "plays.db"

        private val thread = Dispatchers.IO.limitedParallelism(1)
        private val scope = CoroutineScope(SupervisorJob() + thread)

        private val instance = PlayStatsStore()

        /**
         * The one store, its connection on the file in [directory]: a call after the data folder changed (the user data
         * moved to /Omega) closes the old connection and opens the file there.
         */
        fun get(directory: File): PlayStatsStore = instance.apply {
            synchronized(this) {
                val file = File(directory, FILE)
                if (file != target) {
                    closeConnection()
                    target = file
                }
            }
        }

        /** Runs [block] (the move of the data folder) with plays.db closed; a call meanwhile waits, the first after opens it in [data]. */
        fun <T> moving(data: File, block: () -> T): T = synchronized(instance) {
            instance.closeConnection()
            try {
                block()
            } finally {
                instance.target = File(data, FILE)
            }
        }
    }
}
