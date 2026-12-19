package com.sinjunyoung.omega.ui.esde

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import com.sinjunyoung.omega.esde.ThemeData
import com.sinjunyoung.omega.esde.WavGain
import com.sinjunyoung.omega.esde.WavInfo
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import java.io.File
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap

/** ES-DE's navigation sounds, in the order of NavigationSoundsID; the name is the theme's `<sound name>` and the fallback file. */
enum class NavSound(val file: String) {
    SYSTEMBROWSE("systembrowse"),
    QUICKSYSSELECT("quicksysselect"),
    SELECT("select"),
    BACK("back"),
    SCROLL("scroll"),
    FAVORITE("favorite"),
    LAUNCH("launch"),
}

/**
 * ES-DE's NavigationSounds: one set for the whole app, taken from the `all` view of the first system theme that has one
 * (ViewController::preload), each missing sound or file falling back to ES-DE's own wav. Kept for the app's life so the
 * launch sound plays on into the game. Playing a sound that's still playing starts it over, as Sound::play does.
 */
object NavigationSounds {
    private const val TAG = "OmegaTheme"
    private const val ASSETS = "esde/sounds"

    /**
     * Not ES-DE's (which mixes them at 70%): theme sounds are mostly quiet clicks, far below game audio, and below 4x they
     * can't be heard, so they're always played at four times the file's level.
     */
    const val VOLUME = 400

    /** One loaded set: its pool and, per sound, the sample, its length and the last stream played; [loaded] by sample id. */
    private class SoundSet(val pool: SoundPool, val keys: List<String>) {
        val samples = IntArray(NavSound.entries.size)
        val loaded = ConcurrentHashMap<Int, Boolean>()
        val lengths = LongArray(NavSound.entries.size)
        val streams = IntArray(NavSound.entries.size)
        val started = LongArray(NavSound.entries.size)
    }

    /** The set [play] uses; swapped whole by [load], so playing never waits for files being read. */
    @Volatile
    private var current: SoundSet? = null

    /** The theme file for each sound, or null for ES-DE's own; null [theme] means the theme has no `all` view anywhere. */
    fun themePaths(theme: ThemeData?): List<String?> = NavSound.entries.map { sound ->
        theme?.element("all", "sound_${sound.file}", "sound")?.path("path")?.takeIf { !it.startsWith(":") && File(it).isFile }
    }

    /** Keeps two loads from making the same set at once; [play] doesn't take it. */
    private val loading = Any()

    /**
     * Loads the set unless it's the one already loaded; reads files, so call it off the main thread. [volume] above 100
     * plays louder copies of the files (see [WavGain]).
     */
    fun load(context: Context, paths: List<String?>, volume: Int = 100): Unit = synchronized(loading) {
        val app = context.applicationContext
        val keys = NavSound.entries.mapIndexed { index, sound -> (paths.getOrNull(index) ?: ":${sound.file}") + "@$volume" }
        if (keys == current?.keys) {
            return@synchronized
        }
        val created = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()
        val set = SoundSet(created, keys)
        // The callback comes on the main thread, maybe while the rest are still loading here: it takes no lock.
        created.setOnLoadCompleteListener { _, sampleId, status ->
            set.loaded[sampleId] = status == 0
            if (status != 0) {
                Log.w(TAG, "Navigation sound sample $sampleId of ${keys.joinToString()} failed to load")
            }
        }
        NavSound.entries.forEachIndexed { index, sound ->
            val path = paths.getOrNull(index)
            val gain = volume / 100f
            val loaded = if (gain > 1f) {
                loadLouder(app, created, sound, path, gain)
            } else {
                null
            } ?: path?.let { loadFile(created, it) } ?: loadBundled(app, created, sound)
            set.samples[index] = loaded?.first ?: 0
            set.lengths[index] = loaded?.second ?: 0L
        }
        val previous = current
        current = set
        if (previous != null) {
            synchronized(previous) { previous.pool.release() }
        }
    }

    /** Sound::play; [skipIfPlaying] is the textlist's held-key case, where a sound still playing isn't started over. */
    fun play(sound: NavSound, skipIfPlaying: Boolean = false) {
        if (!ThemeSettings.navigationSounds) {
            return
        }
        val set = current ?: return
        synchronized(set) {
            if (set !== current) {
                return
            }
            val index = sound.ordinal
            if (set.loaded[set.samples[index]] != true) {
                return
            }
            val now = SystemClock.uptimeMillis()
            if (set.streams[index] != 0) {
                if (now - set.started[index] < set.lengths[index]) {
                    if (skipIfPlaying) {
                        return
                    }
                    set.pool.stop(set.streams[index])
                }
            }
            set.streams[index] = set.pool.play(set.samples[index], 1f, 1f, 1, 0, 1f)
            set.started[index] = now
        }
    }

    /** A louder copy in the cache, made from the theme's file or the bundled one; null to play the original instead. */
    private fun loadLouder(context: Context, soundPool: SoundPool, sound: NavSound, path: String?, gain: Float): Pair<Int, Long>? = try {
        val bytes = if (path != null) File(path).readBytes() else context.assets.open("$ASSETS/${sound.file}.wav").use { it.readBytes() }
        val louder = WavGain.amplify(bytes, gain)
        if (louder == null) {
            null
        } else {
            val length = louder.inputStream().use { WavInfo.durationMs(it) } ?: 0L
            val name = "${sound.file}-${(path ?: "default").hashCode().toUInt().toString(16)}-${(gain * 100).toInt()}.wav"
            val copy = File(File(context.cacheDir, "esde-sounds").apply { mkdirs() }, name)
            copy.writeBytes(louder)
            soundPool.load(copy.path, 1) to length
        }
    } catch (e: Exception) {
        Log.w(TAG, "Louder navigation sound ${path ?: sound.file} couldn't be made: ${e.message}")
        null
    }

    private fun loadFile(soundPool: SoundPool, path: String): Pair<Int, Long>? = try {
        val length = File(path).inputStream().use { WavInfo.durationMs(it) }
        if (length == null) {
            Log.w(TAG, "Navigation sound $path isn't a WAV file, using the default")
            null
        } else {
            soundPool.load(path, 1) to length
        }
    } catch (e: Exception) {
        Log.w(TAG, "Navigation sound $path couldn't be read: ${e.message}")
        null
    }

    private fun loadBundled(context: Context, soundPool: SoundPool, sound: NavSound): Pair<Int, Long>? {
        val name = "$ASSETS/${sound.file}.wav"
        return try {
            val length = context.assets.open(name).use { WavInfo.durationMs(it) } ?: 0L
            val sample = try {
                context.assets.openFd(name).use { soundPool.load(it, 1) }
            } catch (e: FileNotFoundException) {
                // A compressed asset has no file descriptor; play it from a copy.
                val copy = File(context.cacheDir, name)
                if (!copy.isFile) {
                    copy.parentFile?.mkdirs()
                    context.assets.open(name).use { input -> copy.outputStream().use { input.copyTo(it) } }
                }
                soundPool.load(copy.path, 1)
            }
            sample to length
        } catch (e: Exception) {
            Log.w(TAG, "Default navigation sound $name couldn't be read: ${e.message}")
            null
        }
    }
}
