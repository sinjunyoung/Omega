package com.sinjunyoung.omega.home

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.library.CustomBoxart
import com.sinjunyoung.omega.library.LocalBoxart
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomLibrary
import com.sinjunyoung.omega.library.RomSources
import com.sinjunyoung.omega.library.ScanProgress
import com.sinjunyoung.omega.net.NetShare
import com.sinjunyoung.omega.net.NetShares
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import com.sinjunyoung.omega.update.UpdateCenter
import java.text.Collator
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.library.RomMetadataStore
import com.sinjunyoung.omega.scraper.ScrapedCache
import com.sinjunyoung.omega.scraper.ScrapedGame
import com.sinjunyoung.omega.scraper.ScrapedMedia
import com.sinjunyoung.omega.scraper.ScrapedMediaKind
import com.sinjunyoung.omega.scraper.ScraperSettings
import com.sinjunyoung.omega.scraper.ScraperWorker
import java.io.File
import java.util.UUID

class HomeController(private val context: Context) {
    private val paths = AppPaths(context)
    private val sources = RomSources(context)
    private val netShares = NetShares(context)
    private val library = RomLibrary(context, paths, sources)
    private val store = HomeLayoutStore(paths.root, paths.roms)
    private val settings = HomeSettings(context)
    private val marksStore = GameMarksStore(paths.root)
    private val playStats = PlayStatsStore.get(paths.data)
    private val scraperSettings = ScraperSettings(context)
    private val scrapedCache = ScrapedCache { RomMetadataStore.get(paths) }
    private var scanned: List<RomEntry> = emptyList()
    private var pendingRefresh = false
    private val boards = mutableMapOf<String, String>()
    var loaded = false
        private set

    var layout by mutableStateOf(HomeLayout())
        private set

    var roms by mutableStateOf<Map<String, RomEntry>>(emptyMap())
    private var allGamesCache: Pair<Map<String, RomEntry>, List<String>>? = null
        private set

    private val savedMarks = marksStore.load()

    /** marks.json's old history list, carried over to the play database once at [load]. */
    private val savedHistory = savedMarks.history

    // The history list comes from the play database, read at [load] off the main thread (plays.db is on shared storage).
    var marks by mutableStateOf(savedMarks.copy(history = emptyList()))
        private set

    /** Play counts, last played and play times, by ROM key; read at [load]. */
    var plays by mutableStateOf<Map<String, PlayStat>>(emptyMap())
        private set

    var scan by mutableStateOf<ScanProgress?>(null)
        private set

    var folders by mutableStateOf(sources.folders())
        private set

    /** Samba shared folders added as sources. */
    var networks by mutableStateOf(netShares.all())
        private set

    var autoSystemFolders by mutableStateOf(settings.autoSystemFolders)
        private set

    var tileSize by mutableStateOf(settings.tileSize)
        private set

    var thumbnailsOnMobile by mutableStateOf(settings.thumbnailsOnMobile)
        private set

    /** Scrape new games after each scan. */
    var scraperEnabled by mutableStateOf(scraperSettings.enabled)
        private set

    /** The user's ScreenScraper account name; empty when none is set. */
    var scraperUser by mutableStateOf(scraperSettings.user)
        private set

    init {
        ThumbnailManager.init(context)
        ThumbnailManager.allowMetered = settings.thumbnailsOnMobile
    }

    suspend fun load() {
        if (!loaded) {
            try {
                val (all, history) = playStats.io {
                    importHistory(savedHistory)
                    all() to history(GameMarks.HISTORY_SIZE)
                }
                plays = all
                marks = marks.copy(history = history)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "play database not read", e)
            }
            val cached = withContext(Dispatchers.IO) { library.cached() }
            if (cached.isNotEmpty()) {
                show(cached)
            }
        }
        refresh()
    }

    suspend fun refresh() = refresh { false }

    suspend fun rescanAll() = refresh { true }

    suspend fun rescanFolder(folderId: String) {
        val games = folder(folderId)?.games?.toSet() ?: return
        refresh { it in games }
    }

    private suspend fun refresh(reidentify: (String) -> Boolean) {
        if (scan != null) {
            Log.i(TAG, "refresh while a scan runs: queued")
            pendingRefresh = true
            return
        }
        Log.i(TAG, "refresh requested (rescan all: ${reidentify("")})")
        UpdateCenter.ensureGameDb(context)
        if (scan != null) {
            pendingRefresh = true
            return
        }
        scan = ScanProgress(0, 0)
        ThumbnailManager.active = false
        Log.i(TAG, "refresh: scan starting")
        try {
            coroutineScope {
                // A scan that does not end (it has hung on a network folder) leaves the stacks of the
                // app's threads in the log, so the place it waits shows without a debugger.
                val watchdog = launch(Dispatchers.Default) {
                    delay(STALL_MS)
                    Log.w(TAG, "scan still running after $STALL_MS ms, at ${scan?.done}/${scan?.total}")
                    logThreads()
                    delay(STALL_MS)
                    Log.w(TAG, "scan still running after ${STALL_MS * 2} ms")
                    logThreads()
                }
                try {
                    show(library.scan(reidentify) { progress -> scan = progress })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The games shown stay as they were; the next refresh tries again
                    Log.e(TAG, "scan failed", e)
                } finally {
                    watchdog.cancel()
                }
            }
            Log.i(TAG, "refresh: done")
        } finally {
            scan = null
            ThumbnailManager.active = true
        }
        ThumbnailManager.enqueue(roms.values.toList())
        ScraperWorker.schedule(context, settings.thumbnailsOnMobile)
        if (pendingRefresh) {
            pendingRefresh = false
            refresh { false }
        }
    }

    private suspend fun show(list: List<RomEntry>) {
        val base = if (loaded) layout else withContext(files) { store.load() }
        loaded = true
        boards.clear()
        scanned = list
        applyTitles()
        update(relabelSystemFolders(base.sync(refs(list), autoSystemFolders, ::folderNameFor, ::newId)).withCustomCollections(customCollectionIds()))
    }

    private fun relabelSystemFolders(source: HomeLayout): HomeLayout = HomeLayout(
        source.items.map { item ->
            val system = (item as? HomeItem.Folder)?.system
            if (item is HomeItem.Folder && system != null) item.copy(name = folderNameFor(system)) else item
        },
    )

    suspend fun import(uris: List<Uri>): ImportResult {
        var imported = 0
        val failed = mutableListOf<String>()
        for (uri in uris) {
            try {
                library.import(uri)
                imported++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += e.message ?: uri.toString()
            }
        }
        refresh()
        return ImportResult(imported, failed)
    }

    suspend fun addFolder(path: String) {
        sources.addFolder(path)
        folders = sources.folders()
        refresh()
    }

    suspend fun removeFolder(path: String) {
        sources.removeFolder(path)
        folders = sources.folders()
        refresh()
    }

    suspend fun addNetwork(share: NetShare) {
        networks = withContext(Dispatchers.IO) {
            netShares.add(share)
            netShares.all()
        }
        refresh()
    }

    suspend fun removeNetwork(id: String) {
        networks = withContext(Dispatchers.IO) {
            netShares.remove(id)
            netShares.all()
        }
        refresh()
    }

    fun isImported(rom: String): Boolean = roms[rom]?.let(library::isImported) ?: true

    suspend fun delete(rom: String) {
        val entry = roms[rom]
        withContext(Dispatchers.IO) {
            if (entry == null || library.isImported(entry)) {
                File(rom).delete()
            } else {
                sources.hide(rom)
            }
        }
        update(layout.remove(rom))
        updateMarks(marks.forget(rom))
        try {
            plays = playStats.io {
                forget(rom)
                all()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "play record of $rom not removed", e)
        }
        refresh()
    }

    fun hiddenRoms(): List<String> = sources.hidden().sortedBy { File(it).name.lowercase() }

    suspend fun unhide(paths: List<String>) {
        withContext(Dispatchers.IO) { sources.unhide(paths) }
        refresh()
    }

    fun iconFor(rom: RomEntry): File? = library.iconFor(rom)

    fun thumbnailFor(rom: RomEntry): File? = ThumbnailManager.store()?.fileFor(rom)

    /** The user's own box art (set in Omega, or beside the game), then the scraped cover. */
    fun boxartFor(rom: RomEntry): File? =
        CustomBoxart.find(paths.userRoot, rom) ?: LocalBoxart.find(rom) ?: ScrapedMedia.find(paths.userRoot, rom, ScrapedMediaKind.COVER)

    /** A scraped media file of [rom]. */
    fun scrapedMedia(rom: RomEntry, kind: ScrapedMediaKind): File? = ScrapedMedia.find(paths.userRoot, rom, kind)

    /** What ScreenScraper said about [rom], when it found it. */
    fun scraped(rom: RomEntry): ScrapedGame? = scrapedCache[rom.key]

    fun updateScraperEnabled(enabled: Boolean) {
        scraperSettings.enabled = enabled
        scraperEnabled = enabled
        if (enabled) ScraperWorker.schedule(context, settings.thumbnailsOnMobile) else ScraperWorker.cancel(context)
    }

    /** Saves the account (empty to remove it) and scrapes again with it: it may lift the day's limit that stopped the last run. */
    fun updateScraperAccount(user: String, password: String) {
        scraperSettings.user = user
        scraperSettings.password = if (user.isBlank()) "" else password
        scraperUser = scraperSettings.user
        scrapeNow()
    }

    /** Runs the scraper now, even when it doesn't run after scans or was paused by the day's limit. */
    fun scrapeNow() {
        scraperSettings.pausedUntil = 0L
        ScraperWorker.schedule(context, settings.thumbnailsOnMobile, manual = true)
    }

    /** Forgets the games ScreenScraper didn't find, and asks for them again. */
    fun retryScrapeMisses() {
        background.launch {
            try {
                RomMetadataStore.get(paths).forgetNotFound()
            } catch (e: Exception) {
                Log.w(TAG, "games not found by the scraper not forgotten", e)
            }
            scrapeNow()
        }
    }

    fun updateAutoSystemFolders(enabled: Boolean) {
        settings.autoSystemFolders = enabled
        autoSystemFolders = enabled
    }

    fun updateTileSize(size: TileSize) {
        settings.tileSize = size
        tileSize = size
    }

    fun updateThumbnailsOnMobile(enabled: Boolean) {
        settings.thumbnailsOnMobile = enabled
        thumbnailsOnMobile = enabled
        ThumbnailManager.allowMetered = enabled
        ThumbnailManager.active = ThumbnailManager.active
    }

    fun retryThumbnails() = ThumbnailManager.retryMissing(roms.values.toList())

    fun groupBySystem() {
        update(layout.groupBySystem(refs(roms.values.toList()), ::folderNameFor))
    }

    fun move(key: String, index: Int) = update(layout.move(key, index))

    fun merge(dragged: String, target: String, folderName: String) = update(layout.merge(dragged, target, folderName, newId()))

    fun addToFolder(rom: String, folderId: String) {
        val customId = HomeItem.CustomCollectionItem.idOf(folderId)
        if (customId != null) {
            updateMarks(marks.addToCollection(customId, rom))
            return
        }
        when (CollectionKind.ofFolderId(folderId)) {
            CollectionKind.FAVORITES -> updateMarks(marks.addFavorite(rom))
            CollectionKind.HISTORY, CollectionKind.ALL -> Unit
            null -> update(layout.addToFolder(rom, folderId))
        }
    }

    fun removeFromCollection(rom: String, kind: CollectionKind) = updateMarks(
        when (kind) {
            CollectionKind.FAVORITES -> marks.toggleFavorite(rom)
            CollectionKind.HISTORY -> {
                changePlays { hide(rom) }
                marks.copy(history = marks.history - rom)
            }
            CollectionKind.ALL -> marks
        },
    )

    fun createCollection(name: String): String {
        val id = newId()
        updateMarks(marks.addCollection(id, name))
        update(layout.withCustomCollections(customCollectionIds()))
        return HomeItem.CustomCollectionItem.folderIdOf(id)
    }

    fun deleteCollection(folderId: String) {
        val id = HomeItem.CustomCollectionItem.idOf(folderId) ?: return
        updateMarks(marks.deleteCollection(id))
        update(layout.withCustomCollections(customCollectionIds()))
    }

    fun removeFromCustomCollection(rom: String, folderId: String) {
        val id = HomeItem.CustomCollectionItem.idOf(folderId) ?: return
        updateMarks(marks.removeFromCollection(id, rom))
    }

    fun customCollections(): List<HomeItem.Folder> = marks.collections.map { resolve(HomeItem.CustomCollectionItem(it.id)) as HomeItem.Folder }

    fun arcadeBoard(rom: RomEntry): String? {
        if (rom.system != GameSystem.ARCADE) {
            return null
        }
        return boards.getOrPut(rom.key) { GameDatabase.get(context).arcadeBoard(rom.title).orEmpty() }.ifEmpty { null }
    }

    fun arcadeBoards(games: List<String>): List<String> = games.mapNotNull { roms[it]?.let(::arcadeBoard) }.distinct()

    fun romDirectories(system: GameSystem): List<File> =
        roms.values.filter { it.system == system }.mapNotNull { it.file.parentFile }.distinct()

    fun toggleFavorite(rom: String) = updateMarks(marks.toggleFavorite(rom))

    fun retitle(rom: String, title: String?) {
        val default = roms[rom]?.defaultTitle
        updateMarks(marks.retitle(rom, title?.takeIf { it.trim() != default }))
        applyTitles()
    }

    /** A launch: counted in the play database, which also orders the history list; written off the main thread. */
    fun played(rom: String) = changePlays { started(rom) }

    /**
     * Changes the play database on its own thread, then shows the counts and the history list read back after it: the
     * game screen opens at once, and the home screen made when it closes reads the play database after this write.
     */
    private fun changePlays(change: PlayStatsStore.() -> Unit) = playStats.later {
        change()
        val all = all()
        val history = history(GameMarks.HISTORY_SIZE)
        withContext(Dispatchers.Main) {
            plays = all
            marks = marks.copy(history = history)
        }
    }

    fun resolve(item: HomeItem): HomeItem = when (item) {
        is HomeItem.Collection -> HomeItem.Folder(
            id = item.kind.folderId,
            name = collectionName(item.kind),
            games = if (item.kind == CollectionKind.ALL) allGames() else marks.games(item.kind).filter { it in roms },
        )
        is HomeItem.CustomCollectionItem -> {
            val collection = marks.collection(item.id)
            HomeItem.Folder(
                id = item.folderId,
                name = collection?.name.orEmpty(),
                games = collection?.games.orEmpty().filter { it in roms },
            )
        }
        else -> item
    }

    fun folder(id: String): HomeItem.Folder? = CollectionKind.ofFolderId(id)
        ?.let { resolve(HomeItem.Collection(it)) as HomeItem.Folder }
        ?: HomeItem.CustomCollectionItem.idOf(id)?.takeIf { marks.collection(it) != null }
            ?.let { resolve(HomeItem.CustomCollectionItem(it)) as HomeItem.Folder }
        ?: layout.folder(id)

    fun newFolderWith(rom: String, name: String) = update(layout.newFolderWith(rom, name, newId()))

    fun removeFromFolder(rom: String) = update(layout.removeFromFolder(rom))

    fun reorderInFolder(folderId: String, rom: String, index: Int) {
        val customId = HomeItem.CustomCollectionItem.idOf(folderId)
        if (customId != null) {
            val games = marks.collection(customId)?.games.orEmpty()
            val others = games - rom
            val target = others.filter { it in roms }.getOrNull(index)
            updateMarks(marks.moveInCollection(customId, rom, target?.let { others.indexOf(it) } ?: others.size))
            return
        }
        when (CollectionKind.ofFolderId(folderId)) {
            CollectionKind.FAVORITES -> {
                val others = marks.favorites - rom
                val target = others.filter { it in roms }.getOrNull(index)
                updateMarks(marks.moveFavorite(rom, target?.let { others.indexOf(it) } ?: others.size))
            }
            CollectionKind.HISTORY, CollectionKind.ALL -> Unit
            null -> update(layout.reorderInFolder(folderId, rom, index))
        }
    }

    fun rename(folderId: String, name: String) {
        val customId = HomeItem.CustomCollectionItem.idOf(folderId)
        if (customId != null) {
            updateMarks(marks.renameCollection(customId, name))
        } else {
            update(layout.rename(folderId, name))
        }
    }

    fun ungroup(folderId: String) = update(layout.ungroup(folderId))

    private fun allGames(): List<String> {
        val current = roms
        allGamesCache?.takeIf { it.first === current }?.let { return it.second }
        val collator = Collator.getInstance()
        val games = current.values.sortedWith(compareBy(collator) { it.displayTitle }).map { it.key }
        allGamesCache = current to games
        return games
    }

    private fun applyTitles() {
        roms = scanned.map { entry -> marks.titles[entry.key]?.let { entry.copy(customTitle = it) } ?: entry }.associateBy { it.key }
    }

    private fun updateMarks(newMarks: GameMarks) {
        marks = newMarks
        background.launch { saveQuietly("marks") { marksStore.save(newMarks) } }
    }

    private fun collectionName(kind: CollectionKind): String = context.getString(
        when (kind) {
            CollectionKind.FAVORITES -> R.string.home_favorites
            CollectionKind.HISTORY -> R.string.home_history
            CollectionKind.ALL -> R.string.home_all
        },
    )

    private fun update(newLayout: HomeLayout) {
        layout = newLayout
        background.launch { saveQuietly("layout") { store.save(newLayout) } }
    }

    private inline fun saveQuietly(what: String, save: () -> Unit) {
        try {
            save()
        } catch (e: Exception) {
            Log.w(TAG, "$what not saved", e)
        }
    }

    private fun customCollectionIds(): List<String> = marks.collections.map { it.id }

    private fun refs(list: List<RomEntry>): List<RomRef> = list.map { RomRef(it.key, it.system.name) }

    private fun folderNameFor(system: String): String =
        GameSystem.entries.firstOrNull { it.name == system }?.let { context.getString(it.shortNameRes) } ?: system

    private fun newId(): String = UUID.randomUUID().toString()

    data class ImportResult(val imported: Int, val failed: List<String>)

    private fun logThreads() {
        for ((thread, stack) in Thread.getAllStackTraces()) {
            val frames = stack.take(30)
            if (frames.none { it.className.startsWith("com.sinjunyoung") || it.className.startsWith("com.hierynomus") }) {
                continue
            }
            Log.w(TAG, "thread ${thread.name} (${thread.state}):\n" + frames.joinToString("\n") { "    at $it" })
        }
    }

    private companion object {
        const val TAG = "OmegaHome"
        const val STALL_MS = 20_000L

        /**
         * The layout and marks files are written on one thread, in the order they changed (a drag writes the layout many
         * times; the last one must land last), and read on it too, after the writes queued before. App-wide: a write
         * started as the home screen closes for a game still lands.
         */
        val files = Dispatchers.IO.limitedParallelism(1)
        val background = CoroutineScope(SupervisorJob() + files)
    }
}
