package com.sinjunyoung.omega.home

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class HomeController(context: Context) {
    private val paths = AppPaths(context)
    private val library = RomLibrary(context, paths)
    private val store = HomeLayoutStore(paths.roms.parentFile ?: paths.roms)
    private val settings = HomeSettings(context)
    private var loaded = false

    var layout by mutableStateOf(HomeLayout())
        private set

    var roms by mutableStateOf<Map<String, RomEntry>>(emptyMap())
        private set

    var autoSystemFolders by mutableStateOf(settings.autoSystemFolders)
        private set

    suspend fun refresh() {
        val list = library.list()
        val base = if (loaded) layout else withContext(Dispatchers.IO) { store.load() }
        loaded = true
        roms = list.associateBy { it.file.name }
        update(base.sync(refs(list), autoSystemFolders, ::folderNameFor, ::newId))
    }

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

    suspend fun delete(rom: String) {
        withContext(Dispatchers.IO) { File(paths.roms, rom).delete() }
        update(layout.remove(rom))
        refresh()
    }

    fun updateAutoSystemFolders(enabled: Boolean) {
        settings.autoSystemFolders = enabled
        autoSystemFolders = enabled
    }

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

    private fun refs(list: List<RomEntry>): List<RomRef> = list.map { RomRef(it.file.name, it.system.name) }

    private fun folderNameFor(system: String): String =
        GameSystem.entries.firstOrNull { it.name == system }?.shortName ?: system

    private fun newId(): String = UUID.randomUUID().toString()

    data class ImportResult(val imported: Int, val failed: List<String>)
}
