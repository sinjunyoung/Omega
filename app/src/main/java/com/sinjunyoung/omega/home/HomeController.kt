package com.sinjunyoung.omega.home

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.CoreDownloadProgress
import com.sinjunyoung.omega.core.CorePrefetcher
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomLibrary
import com.sinjunyoung.omega.library.RomSources
import com.sinjunyoung.omega.library.ScanProgress
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class HomeController(private val context: Context) {
    private val paths = AppPaths(context)
    private val sources = RomSources(context)
    private val library = RomLibrary(context, paths, sources)
    private val store = HomeLayoutStore(paths.root, paths.roms)
    private val settings = HomeSettings(context)
    private var loaded = false

    var layout by mutableStateOf(HomeLayout())
        private set

    var roms by mutableStateOf<Map<String, RomEntry>>(emptyMap())
        private set

    var scan by mutableStateOf<ScanProgress?>(null)
        private set

    var coreDownload by mutableStateOf<CoreDownloadProgress?>(null)
        private set

    private val prefetcher = CorePrefetcher(paths)

    var folders by mutableStateOf(sources.folders())
        private set

    var autoSystemFolders by mutableStateOf(settings.autoSystemFolders)
        private set

    var tileSize by mutableStateOf(settings.tileSize)
        private set

    var thumbnailsOnMobile by mutableStateOf(settings.thumbnailsOnMobile)
        private set

    init {
        ThumbnailManager.init(context)
        ThumbnailManager.allowMetered = settings.thumbnailsOnMobile
    }

    suspend fun load() {
        if (!loaded) {
            val cached = withContext(Dispatchers.IO) { library.cached() }
            if (cached.isNotEmpty()) {
                show(cached)
            }
        }
        refresh()
    }

    suspend fun refresh() {
        if (scan != null) {
            return
        }
        scan = ScanProgress(0, 0)
        ThumbnailManager.active = false
        try {
            show(library.scan { progress -> scan = progress })
        } finally {
            scan = null
            ThumbnailManager.active = true
        }
        ThumbnailManager.enqueue(roms.values.toList())
        prefetchCores()
    }

    private suspend fun prefetchCores() {
        if (coreDownload != null) {
            return
        }
        val systems = roms.values.map { it.system }.toSet()
        if (prefetcher.missing(systems).isEmpty()) {
            return
        }
        try {
            prefetcher.prefetch(systems) { coreDownload = it }
        } finally {
            coreDownload = null
        }
    }

    private suspend fun show(list: List<RomEntry>) {
        val base = if (loaded) layout else withContext(Dispatchers.IO) { store.load() }
        loaded = true
        roms = list.associateBy { it.key }
        update(relabelSystemFolders(base.sync(refs(list), autoSystemFolders, ::folderNameFor, ::newId)))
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
        refresh()
    }

    fun iconFor(rom: RomEntry): File? = library.iconFor(rom)

    fun thumbnailFor(rom: RomEntry): File? = ThumbnailManager.store()?.fileFor(rom)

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
        update(layout.groupBySystem(refs(roms.values.toList()), GameSystem.entries.map { it.name }, ::folderNameFor))
    }

    fun move(key: String, index: Int) = update(layout.move(key, index))

    fun merge(dragged: String, target: String, folderName: String) = update(layout.merge(dragged, target, folderName, newId()))

    fun addToFolder(rom: String, folderId: String) = update(layout.addToFolder(rom, folderId))

    fun newFolderWith(rom: String, name: String) = update(layout.newFolderWith(rom, name, newId()))

    fun removeFromFolder(rom: String) = update(layout.removeFromFolder(rom))

    fun reorderInFolder(folderId: String, rom: String, index: Int) = update(layout.reorderInFolder(folderId, rom, index))

    fun rename(folderId: String, name: String) = update(layout.rename(folderId, name))

    fun ungroup(folderId: String) = update(layout.ungroup(folderId))

    private fun update(newLayout: HomeLayout) {
        layout = newLayout
        store.save(newLayout)
    }

    private fun refs(list: List<RomEntry>): List<RomRef> = list.map { RomRef(it.key, it.system.name) }

    private fun folderNameFor(system: String): String =
        GameSystem.entries.firstOrNull { it.name == system }?.let { context.getString(it.shortNameRes) } ?: system

    private fun newId(): String = UUID.randomUUID().toString()

    data class ImportResult(val imported: Int, val failed: List<String>)
}
