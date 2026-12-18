package com.sinjunyoung.omega.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.scraper.ScraperState
import com.sinjunyoung.omega.scraper.ScreenScraper

/** The scraper's state for a menu's subtitle: its progress while it runs, why it stopped, else nothing. */
@Composable
fun scraperStatus(): String? {
    val progress by ScraperState.progress.collectAsState()
    val stopped by ScraperState.stopped.collectAsState()
    progress?.let { return stringResource(R.string.scraper_running, it.done, it.total, it.found) }
    return when (stopped) {
        ScreenScraper.StopReason.QUOTA -> stringResource(R.string.scraper_stopped_quota)
        ScreenScraper.StopReason.CLOSED -> stringResource(R.string.scraper_stopped_closed)
        ScreenScraper.StopReason.BUSY -> stringResource(R.string.scraper_stopped_busy)
        ScreenScraper.StopReason.REFUSED -> stringResource(R.string.scraper_stopped_refused)
        ScreenScraper.StopReason.NETWORK -> stringResource(R.string.scraper_stopped_network)
        null -> null
    }
}
