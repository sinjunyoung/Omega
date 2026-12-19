package com.sinjunyoung.omega.thumbnail

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.home.BackgroundWork
import com.sinjunyoung.omega.library.LocalBoxart
import com.sinjunyoung.omega.library.RomEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object ThumbnailManager {
    private const val TAG = "OmegaThumbs"
    private const val WORKERS = 3

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val queue = LinkedHashMap<String, RomEntry>()
    private val inFlight = HashSet<String>()
    private val _revision = MutableStateFlow(0)
    private var started = false
    private var store: ThumbnailStore? = null
    private var connectivity: ConnectivityManager? = null

    @Volatile
    var active = false
        set(value) {
            field = value
            if (value) wake.trySend(Unit)
        }

    @Volatile
    var allowMetered = false

    val revision: StateFlow<Int> get() = _revision

    fun init(context: Context) {
        synchronized(this) {
            if (started) {
                return
            }
            started = true
            store = ThumbnailStore(AppPaths(context).thumbnails)
            connectivity = context.getSystemService(ConnectivityManager::class.java)
        }
        repeat(WORKERS) { scope.launch { work() } }
    }

    fun store(): ThumbnailStore? = store

    fun enqueue(roms: List<RomEntry>) {
        val target = store ?: return
        synchronized(queue) {
            roms.filter { it.info?.thumb != null && !it.prefersIcon && it.key !in queue && !LocalBoxart.hasFolder(it) && target.needsDownload(it) }.forEach { queue[it.key] = it }
        }
        wake.trySend(Unit)
    }

    fun prioritize(roms: List<RomEntry>) {
        val target = store ?: return
        synchronized(queue) {
            val front = roms.filter { it.info?.thumb != null && !it.prefersIcon && !LocalBoxart.hasFolder(it) && target.needsDownload(it) }
            if (front.isEmpty()) {
                return
            }
            val rest = LinkedHashMap(queue)
            queue.clear()
            front.forEach { queue[it.key] = it }
            rest.forEach { (key, value) -> queue.putIfAbsent(key, value) }
        }
        wake.trySend(Unit)
    }

    /** Forgets the box art not found before (off the main thread: it walks the box art folder) and asks again. */
    fun retryMissing(roms: List<RomEntry>) {
        val target = store ?: return
        scope.launch(Dispatchers.IO) {
            runCatching { target.clearMisses() }.onFailure { Log.w(TAG, "misses not cleared", it) }
            enqueue(roms)
        }
    }

    private fun canRun(): Boolean {
        if (!active || BackgroundWork.gameRunning) {
            return false
        }
        val manager = connectivity ?: return false
        if (manager.activeNetwork == null) {
            return false
        }
        return allowMetered || !manager.isActiveNetworkMetered
    }

    private fun next(): RomEntry? = synchronized(queue) {
        val entry = queue.entries.firstOrNull { it.key !in inFlight } ?: return null
        queue.remove(entry.key)
        inFlight += entry.key
        entry.value
    }

    private suspend fun work() {
        while (true) {
            if (!canRun()) {
                withTimeoutOrNull(30_000) { wake.receive() }
                delay(500)
                continue
            }
            val rom = next()
            if (rom == null) {
                wake.receive()
                continue
            }
            val result = try {
                store?.download(rom) ?: ThumbnailStore.Result.FAILED
            } catch (e: Exception) {
                ThumbnailStore.Result.FAILED
            } finally {
                synchronized(queue) { inFlight -= rom.key }
            }
            when (result) {
                ThumbnailStore.Result.DOWNLOADED -> {
                    Log.i(TAG, "downloaded: ${rom.system.name}/${rom.info?.thumb}")
                    _revision.update { it + 1 }
                }
                ThumbnailStore.Result.MISSING -> Unit
                ThumbnailStore.Result.FAILED -> {
                    Log.w(TAG, "download failed: ${rom.info?.thumb}")
                    delay(5_000)
                }
            }
        }
    }
}
