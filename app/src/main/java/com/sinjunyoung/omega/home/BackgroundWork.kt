package com.sinjunyoung.omega.home

import android.content.Context
import android.util.Log
import com.sinjunyoung.omega.scraper.ScraperWorker
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import com.sinjunyoung.omega.thumbnail.ThumbnailWorker

/**
 * Box art downloads and the scraper run only while no game is on: a game takes the memory, CPU and network for itself
 * (a 3DS game with the scraper going was killed for low memory). Starting a game stops what is running and holds
 * what would start; leaving it schedules the scraper again, and the home screen turns box art back on.
 */
object BackgroundWork {
    private const val TAG = "OmegaBackground"

    @Volatile
    var gameRunning = false
        private set

    fun gameStarted(context: Context) {
        gameRunning = true
        ThumbnailManager.active = false
        ThumbnailWorker.cancel(context)
        ScraperWorker.cancel(context)
        Log.i(TAG, "game started: box art and scraper stopped")
    }

    fun gameEnded(context: Context) {
        gameRunning = false
        ScraperWorker.schedule(context, HomeSettings(context).thumbnailsOnMobile)
        Log.i(TAG, "game ended: background work allowed")
    }
}
