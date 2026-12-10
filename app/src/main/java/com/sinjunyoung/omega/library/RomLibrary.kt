package com.sinjunyoung.omega.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.gamedb.RomIdentifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class RomLibrary(private val context: Context, private val paths: AppPaths) {
    suspend fun list(): List<RomEntry> = withContext(Dispatchers.IO) {
        val identifier = RomIdentifier(GameDatabase.get(context))
        val store = RomMetadataStore(paths.roms.parentFile ?: paths.roms)
        val roms = paths.roms.listFiles().orEmpty()
            .mapNotNull { RomResolver.resolve(it) }
            .map { rom ->
                val cached = store.get(rom.file)
                val info = if (cached != null) {
                    cached.info
                } else {
                    identifier.identify(rom).also { store.put(rom.file, it) }
                }
                rom.copy(info = info)
            }
        store.retainOnly(roms.map { it.file.name }.toSet())
        store.save()
        roms.sortedWith(compareBy({ it.system.ordinal }, { it.displayTitle.lowercase() }))
    }

    suspend fun import(uri: Uri): RomEntry = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: throw IOException("Unknown file name")
        if (!RomArchive.isArchiveName(name) && GameSystem.fromExtension(name.substringAfterLast('.', "")) == null) {
            throw UnsupportedRomException(name)
        }
        val target = File(paths.roms, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { input.copyTo(it) }
        } ?: throw IOException("Cannot open $uri")
        RomResolver.resolve(target) ?: run {
            target.delete()
            throw UnsupportedRomException(name)
        }
    }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
}

class UnsupportedRomException(val fileName: String) : Exception(fileName)
