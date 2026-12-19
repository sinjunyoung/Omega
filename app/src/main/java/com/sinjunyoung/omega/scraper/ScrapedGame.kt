package com.sinjunyoung.omega.scraper

/**
 * What ScreenScraper said about a game, kept in library.db's scraped table. [found] false records a search that found
 * nothing, so the game is not asked for again until [ScrapedGame.RETRY_NOT_FOUND_MS] has passed or the user asks.
 * The media are files under /Omega/media ([ScrapedMedia]), not columns here.
 */
data class ScrapedGame(
    val found: Boolean,
    val scrapedAt: Long,
    val ssId: Long? = null,
    val title: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val players: String? = null,
    /** 0 to 1 (ScreenScraper's note out of 20). */
    val rating: Float? = null,
    /** As ScreenScraper gives it: "1991-07-23", "1991-07" or "1991". */
    val releaseDate: String? = null,
    /**
     * Runs that ended with some of the found game's media left for later (a timeout, the server busy): the game is asked
     * again until they came or [MAX_MEDIA_RETRIES] runs tried; 0 when nothing is left.
     */
    val mediaRetries: Int = 0,
) {
    /** When a game was asked about, and what came of it. */
    data class Asked(val found: Boolean, val at: Long, val mediaRetries: Int) {
        fun askAgain(now: Long): Boolean =
            if (found) mediaRetries in 1..MAX_MEDIA_RETRIES else now - at > RETRY_NOT_FOUND_MS
    }

    val year: Int? get() = releaseDate?.take(4)?.toIntOrNull()
    val month: Int? get() = releaseDate?.split('-')?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 }
    val day: Int? get() = releaseDate?.split('-')?.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..31 }

    companion object {
        /** A game ScreenScraper did not know is asked for again after this long: someone may have added it. */
        const val RETRY_NOT_FOUND_MS = 30L * 24 * 60 * 60 * 1000

        /** Runs that try again for media that didn't come; after them the game keeps what it has. */
        const val MAX_MEDIA_RETRIES = 3

        fun notFound(now: Long = System.currentTimeMillis()) = ScrapedGame(found = false, scrapedAt = now)
    }
}
