package com.sinjunyoung.omega.scraper

import com.sinjunyoung.omega.library.RomMetadataStore

/**
 * The found games' scraped data for the home screens, read from library.db once and again only after the scraper adds
 * a game ([ScraperState.revision]), so a look-up while drawing is a map read.
 */
class ScrapedCache(private val store: () -> RomMetadataStore) {
    @Volatile
    private var revision = -1

    @Volatile
    private var games: Map<String, ScrapedGame> = emptyMap()

    operator fun get(key: String): ScrapedGame? {
        val current = ScraperState.revision.value
        if (current != revision) {
            synchronized(this) {
                if (current != revision) {
                    games = runCatching { store().allScraped() }.getOrDefault(games)
                    revision = current
                }
            }
        }
        return games[key]
    }

    /** Read again at the next look-up (the user forgot what was scraped). */
    fun invalidate() {
        revision = -1
    }
}
