package com.sinjunyoung.omega.scraper

import android.util.Log
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.home.BackgroundWork
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.library.RomMetadataStore
import com.sinjunyoung.omega.library.ZipNames
import java.io.File
import java.util.zip.CRC32

/** Scrapes one game: looks it up, keeps what ScreenScraper said in [store], and downloads its media under [userRoot]. */
class GameScraper(private val client: ScreenScraper, private val store: RomMetadataStore, private val userRoot: File) {
    /**
     * True when the game was found. Throws [ScreenScraper.Stop] when the run must stop. [mediaRetries] is how many runs
     * already left some of its media for later ([ScrapedGame.mediaRetries]).
     */
    fun scrape(rom: RomEntry, mediaRetries: Int = 0): Boolean {
        val systemId = ScreenScraperSystems.id(rom.system) ?: return false
        val regions = regions(rom)
        val coverTypes = ScrapedMediaKind.COVER.ssTypesFor(rom.system)
        var found: ScreenScraper.Lookup.Found? = null
        for (query in queries(rom, systemId)) {
            val lookup = client.lookup(query, regions, LANGUAGES, coverTypes)
            if (lookup is ScreenScraper.Lookup.Found) {
                found = lookup
                break
            }
        }
        if (found == null) {
            store.putScraped(rom.key, ScrapedGame.notFound())
            Log.i(TAG, "not found: ${rom.system.name} ${rom.file.name}")
            return false
        }
        var downloaded = 0
        var later = 0
        for ((kind, link) in found.media) {
            // A game started: the rest of the media wait for the next run, which asks for this game again (nothing is
            // written for it until its media are done).
            if (BackgroundWork.gameRunning) return false
            // A file already there (put there by the user, or left by an earlier run) is kept.
            if (ScrapedMedia.has(userRoot, rom, kind)) continue
            val extension = if (kind.video) "mp4" else link.format.takeIf { it in IMAGE_FORMATS } ?: "png"
            val target = ScrapedMedia.target(userRoot, rom, kind, extension)
            when (client.download(link, target, kind.video)) {
                ScreenScraper.MediaResult.SAVED -> downloaded++
                ScreenScraper.MediaResult.LATER -> later++
                ScreenScraper.MediaResult.UNAVAILABLE -> Unit
            }
            ScrapedMedia.changed(target.parentFile!!)
        }
        // Written after the media: a stop in between asks for the game again rather than leaving it without them. Media
        // left for later have the game asked again by the next runs, a few times at most.
        store.putScraped(rom.key, found.game.copy(mediaRetries = if (later > 0) mediaRetries + 1 else 0))
        Log.i(TAG, "scraped: ${rom.system.name} ${rom.file.name} as ${found.game.title}, $downloaded media" + if (later > 0) ", $later for later" else "")
        return true
    }

    /**
     * The searches to try, in order, until one finds the game: the file's own name with its CRC-32 and size where they
     * identify it; then the name Omega identified it as (No-Intro's), for a renamed or patched file; then the file name
     * without its tags in brackets and version, as UltimateEnd searched.
     */
    private fun queries(rom: RomEntry, systemId: Int): List<ScreenScraper.Query> {
        val queries = ArrayList<ScreenScraper.Query>()
        val file = rom.file
        val inside = rom.archiveEntry?.takeIf { rom.system != GameSystem.ARCADE }
        val name = when {
            !rom.system.identifiable || file.isDirectory -> rom.title
            inside != null -> inside.substringAfterLast('/')
            else -> file.name
        }
        val extension = name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 4 && '.' in name }
        queries += checksumQuery(rom, systemId, name, inside) ?: ScreenScraper.Query(systemId, name)
        rom.info?.name?.let { identified ->
            queries += ScreenScraper.Query(systemId, if (extension != null) "$identified.$extension" else identified)
        }
        val stem = if (extension != null) name.removeSuffix(".$extension") else name
        val bare = stem.replace(TAGS, "").replace(VERSION, "").trim()
        if (bare.isNotEmpty() && bare != stem) {
            queries += ScreenScraper.Query(systemId, if (extension != null) "$bare.$extension" else bare)
        }
        return queries.distinctBy { it.name to it.crc }
    }

    /**
     * The file name with size and CRC-32, for the cartridge systems, where a dump's checksum names it: a zip's CRC is in
     * its directory, so it costs no reading (on a share too); a file is read when it's local and small. Disc images
     * (CUE sheets, CHD) have no checksum ScreenScraper would match, and an arcade zip's is not the game's.
     */
    private fun checksumQuery(rom: RomEntry, systemId: Int, name: String, inside: String?): ScreenScraper.Query? {
        if (rom.system !in CHECKSUM_SYSTEMS) {
            return null
        }
        val file = rom.file
        return try {
            when {
                inside != null && file.extension.equals("zip", ignoreCase = true) -> {
                    val items = ZipNames.items(file)
                    val item = items.firstOrNull { it.name == inside }
                        ?: items.firstOrNull { it.name.substringAfterLast('/') == name }
                        ?: return null
                    if (item.crc == 0L) null else ScreenScraper.Query(systemId, name, item.size, hex(item.crc))
                }
                inside != null -> null
                RomFiles.isNetwork(file) || file.length() > MAX_CRC_BYTES -> null
                else -> ScreenScraper.Query(systemId, name, file.length(), hex(crc32(file)))
            }
        } catch (e: Exception) {
            Log.w(TAG, "no checksum for ${file.path}: ${e.message}")
            null
        }
    }

    private fun crc32(file: File): Long {
        val crc = CRC32()
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                crc.update(buffer, 0, count)
            }
        }
        return crc.value
    }

    private fun hex(crc: Long): String = "%08X".format(crc)

    /**
     * Regions for names, dates and media: the game's own first (a Japanese game's Japanese box), then Korea, the world,
     * America, Japan, Europe; UltimateEnd put kr first for Korean users, kept here after the game's own.
     */
    private fun regions(rom: RomEntry): List<String> {
        val own = rom.info?.region?.lowercase().orEmpty()
        val first = when {
            "korea" in own -> "kr"
            "japan" in own -> "jp"
            "usa" in own -> "us"
            "europe" in own -> "eu"
            "world" in own -> "wor"
            else -> null
        }
        return (listOfNotNull(first) + DEFAULT_REGIONS).distinct()
    }

    companion object {
        private const val TAG = "OmegaScraper"

        /** Korean first, then English (the language ScreenScraper has most), then any. */
        private val LANGUAGES = listOf("ko", "en")
        private val DEFAULT_REGIONS = listOf("kr", "wor", "us", "jp", "eu", "ss", "cus")
        private val IMAGE_FORMATS = setOf("png", "jpg", "jpeg", "webp")
        private const val MAX_CRC_BYTES = 64L * 1024 * 1024

        private val CHECKSUM_SYSTEMS = setOf(
            GameSystem.NES, GameSystem.SNES, GameSystem.GB, GameSystem.GBC, GameSystem.GBA, GameSystem.WS, GameSystem.WSC,
            GameSystem.NGP, GameSystem.NGPC, GameSystem.PCE, GameSystem.SMS, GameSystem.GG, GameSystem.N64, GameSystem.NDS, GameSystem.GENESIS, GameSystem.MSX,
        )

        private val TAGS = Regex("""\s*[(\[][^)\]]*[)\]]""")

        /** A version from " v1.1" or " ver 2" on; a roman V alone ("Final Fantasy V") has no digit after it. */
        private val VERSION = Regex("""(?i)\s+v(?:er)?\.?\s?\d[\d.]*.*$""")
    }
}
