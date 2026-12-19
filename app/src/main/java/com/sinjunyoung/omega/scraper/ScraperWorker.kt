package com.sinjunyoung.omega.scraper

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.home.BackgroundWork
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomMetadataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** A scrape under way: [done] of [total] games, [found] of them found. */
data class ScrapeProgress(val done: Int, val total: Int, val found: Int)

/** What the home screens watch: the run's progress, why the last run stopped, and a count bumped as media arrive. */
object ScraperState {
    private val _progress = MutableStateFlow<ScrapeProgress?>(null)
    private val _revision = MutableStateFlow(0)
    private val _stopped = MutableStateFlow<ScreenScraper.StopReason?>(null)

    val progress: StateFlow<ScrapeProgress?> get() = _progress
    val revision: StateFlow<Int> get() = _revision

    /** Why the last run stopped before the end; null when it ended or is running. */
    val stopped: StateFlow<ScreenScraper.StopReason?> get() = _stopped

    internal fun progress(value: ScrapeProgress?) {
        _progress.value = value
    }

    internal fun stopped(reason: ScreenScraper.StopReason?) {
        _stopped.value = reason
    }

    internal fun changed() {
        _revision.update { it + 1 }
    }
}

/**
 * Scrapes the games not yet asked about (and those not found a month ago), after each scan, on an unmetered network
 * unless box art may use mobile data. A run the system stops (WorkManager gives a worker ten minutes) is picked up again
 * later: each game is written as it is done.
 */
class ScraperWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = ScraperSettings(applicationContext)
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        // A game started after this run was queued: leaving the game schedules it again.
        if (BackgroundWork.gameRunning || (!manual && !settings.enabled) || System.currentTimeMillis() < settings.pausedUntil) {
            return@withContext Result.success()
        }
        val paths = AppPaths(applicationContext)
        val store = RomMetadataStore.get(paths)
        val now = System.currentTimeMillis()
        val asked = store.scrapedTimes()
        val pending = store.all().filter { rom ->
            ScreenScraperSystems.id(rom.system) != null && asked[rom.key].let { it == null || it.askAgain(now) }
        }
        if (pending.isEmpty()) {
            return@withContext Result.success()
        }
        Log.i(TAG, "scraping ${pending.size} games (account: ${settings.hasAccount})")
        val client = ScreenScraper(settings.user, settings.password)
        val scraper = GameScraper(client, store, paths.userRoot)
        val done = AtomicInteger()
        val found = AtomicInteger()
        val stop = AtomicReference<ScreenScraper.Stop?>(null)
        ScraperState.stopped(null)
        ScraperState.progress(ScrapeProgress(0, pending.size, 0))

        fun scrapeOne(rom: RomEntry) {
            if (stop.get() != null || isStopped || BackgroundWork.gameRunning) return
            try {
                if (scraper.scrape(rom, asked[rom.key]?.mediaRetries ?: 0)) {
                    found.incrementAndGet()
                    ScraperState.changed()
                }
            } catch (e: ScreenScraper.Stop) {
                stop.compareAndSet(null, e)
                return
            } catch (e: Exception) {
                // One game's trouble (a file that can't be read) doesn't stop the others; it is asked again next run.
                Log.w(TAG, "scrape failed: ${rom.file.path}", e)
            }
            ScraperState.progress(ScrapeProgress(done.incrementAndGet(), pending.size, found.get()))
        }

        try {
            // The first answer says how many threads the account has.
            scrapeOne(pending.first())
            val rest = pending.drop(1).iterator()
            coroutineScope {
                (0 until client.maxThreads).map {
                    async {
                        while (stop.get() == null && !isStopped && !BackgroundWork.gameRunning) {
                            val rom = synchronized(rest) { if (rest.hasNext()) rest.next() else null } ?: break
                            scrapeOne(rom)
                        }
                    }
                }.awaitAll()
            }
        } finally {
            ScraperState.progress(null)
        }
        Log.i(TAG, "scrape run: ${done.get()}/${pending.size} done, ${found.get()} found")
        val reason = stop.get()
        if (reason != null) {
            Log.w(TAG, "scrape stopped: ${reason.reason} (${reason.message})")
            ScraperState.stopped(reason.reason)
        }
        when (reason?.reason) {
            null -> if (isStopped || BackgroundWork.gameRunning) Result.retry() else Result.success()
            ScreenScraper.StopReason.QUOTA -> {
                settings.pausedUntil = nextQuotaReset()
                Result.success()
            }
            ScreenScraper.StopReason.REFUSED -> Result.success()
            ScreenScraper.StopReason.CLOSED, ScreenScraper.StopReason.BUSY, ScreenScraper.StopReason.NETWORK -> Result.retry()
        }
    }

    /** ScreenScraper counts requests by day in France: the next run is after midnight there. */
    private fun nextQuotaReset(): Long {
        val zone = ZoneId.of("Europe/Paris")
        return LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() + 5 * 60_000L
    }

    companion object {
        private const val TAG = "OmegaScraper"
        private const val NAME = "omega-scraper"

        private const val KEY_MANUAL = "manual"

        /** After a scan when the scraper is on; [manual] (the user asked) runs it anyway, in place of a waiting run. */
        fun schedule(context: Context, allowMetered: Boolean, manual: Boolean = false) {
            if (BackgroundWork.gameRunning || (!manual && !ScraperSettings(context).enabled)) {
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<ScraperWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .setInputData(workDataOf(KEY_MANUAL to manual))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, if (manual) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
