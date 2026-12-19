package com.sinjunyoung.omega.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.esde.ThemeCatalog
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.gamedb.RomIdentifier
import com.sinjunyoung.omega.net.NetShares
import com.sinjunyoung.omega.net.SmbFile
import com.sinjunyoung.omega.scraper.ScrapedMedia
import com.sinjunyoung.omega.storage.UserStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

data class ScanProgress(val done: Int, val total: Int)

class RomLibrary(private val context: Context, private val paths: AppPaths, private val sources: RomSources) {
    private val store: RomMetadataStore get() = RomMetadataStore.get(paths)
    private val icons = IconStore(paths.icons)
    private val netShares = NetShares(context)

    fun cached(): List<RomEntry> = store.all().filter { it.file.path !in sources.hidden() }.sortedWith(ORDER)

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun scan(reidentify: (String) -> Boolean = { false }, onProgress: (ScanProgress) -> Unit): List<RomEntry> = withContext(Dispatchers.IO) {
        val started = System.currentTimeMillis()
        LocalBoxart.clear()
        LocalVideos.clear()
        ScanLog.reset()
        // A share that cannot be reached (server off, away from home) keeps its games as last scanned.
        val (shares, offline) = netShares.all().map { SmbFile.of(it, "") }.partition { it.isDirectory }
        offline.forEach { Log.w(TAG, "network folder unreachable, keeping its games: ${it.share.label}") }
        shares.forEach { Log.i(TAG, "scanning network folder ${it.share.label}") }
        val userFolders = sources.folders().map(::File)
        val roots = listOf(paths.roms, paths.legacyRoms).distinctBy { it.path }.filter { it.isDirectory } + userFolders + shares
        val hidden = sources.hidden()
        val excluded = (UserStorage.MOVED + CustomBoxart.FOLDER + ThemeCatalog.FOLDER + ScrapedMedia.FOLDER).map { File(paths.userRoot, it) }
        // Folders this scan could not see into: a share that dropped mid-walk keeps its games as last scanned (as an
        // offline one does); a local one (a card not mounted yet, an added folder gone for now) keeps their rows in
        // library.db, not shown, so its identification and scraped data are there again when it comes back
        val unreadable = java.util.Collections.synchronizedList(ArrayList<File>())
        userFolders.filter { !it.isDirectory }.forEach { folder ->
            Log.w(TAG, "folder not found, keeping its games' records: ${folder.path}")
            unreadable += folder
        }
        val files = RomScanner.collect(roots, excluded, onUnreadable = { unreadable += it }).filter { it.path !in hidden }
        val (unreadableShares, unreadableLocal) = unreadable.toList().partition { RomFiles.isNetwork(it) }
        val kept = (offline.map { it.path } + unreadableShares.map { it.path }).distinct().flatMap { store.under(it) }.distinctBy { it.file.path }
        val retainedRows = unreadableLocal.flatMap { store.under(it.path) }.mapTo(HashSet()) { it.file.path }
        // Files whose scan threw (a broken image, a share that dropped mid-read): left out of this list, but their rows stay
        val failed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val listed = System.currentTimeMillis()
        val database = GameDatabase.get(context)
        val identifier = RomIdentifier(database, icons)
        val done = AtomicInteger()
        var reported = 0
        val worker = Dispatchers.IO.limitedParallelism(4)
        onProgress(ScanProgress(0, files.size))
        val roms = coroutineScope {
            files.map { file ->
                async(worker) {
                    val fileStarted = System.currentTimeMillis()
                    var cached: RomEntry? = null
                    // One file that cannot be read (a broken image, a share that drops mid-read) is
                    // left out of this scan; it must not end the scan, which runs at every start
                    val entry = try {
                        cached = if (reidentify(file.path)) null else store.get(file, database.version)
                        cached ?: RomResolver.resolve(file)?.let { rom ->
                            rom.copy(identification = identifier.identify(rom)).also { store.put(it, database.version) }
                        } ?: run {
                            ScanLog.skipped(file)
                            null
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "scan failed for ${file.path}", e)
                        ScanLog.skipped(file)
                        failed += file.path
                        null
                    } catch (e: OutOfMemoryError) {
                        // A broken header asking for a huge buffer: the allocation failed, nothing was taken, the scan goes on
                        Log.w(TAG, "scan ran out of memory on ${file.path}", e)
                        ScanLog.skipped(file)
                        failed += file.path
                        null
                    }
                    val took = System.currentTimeMillis() - fileStarted
                    if (took > SLOW_FILE_MS && RomFiles.isNetwork(file)) {
                        Log.i(TAG, "network file ${file.name}: $took ms (${if (cached != null) "cached" else "read"})")
                    }
                    val count = done.incrementAndGet()
                    if (count % 25 == 0 || count == files.size) {
                        // From four threads: one at a time, and never back to a smaller count than shown
                        synchronized(done) {
                            if (count > reported) {
                                reported = count
                                onProgress(ScanProgress(count, files.size))
                            }
                        }
                    }
                    entry
                }
            }.awaitAll().filterNotNull()
        } + kept.filter { it.file.path !in hidden }
        val filesDone = System.currentTimeMillis()
        val scanned = roms - kept.toSet()
        LocalBoxart.prepare(scanned, copy = true)
        // Videos are copied from a share only when a theme plays one.
        LocalVideos.prepare(scanned, copy = false)
        Log.i(TAG, "scan phases: folders ${listed - started} ms, files ${filesDone - listed} ms, media ${System.currentTimeMillis() - filesDone} ms")
        store.retainOnly(roms.mapTo(HashSet()) { it.file.path } + failed + retainedRows)
        if (failed.isNotEmpty() || unreadable.isNotEmpty()) {
            Log.w(TAG, "kept the records of ${failed.size} files that failed and of ${unreadable.size} folders not read")
        }
        store.save()
        Log.i(TAG, "scan done: ${roms.size} roms from ${files.size} files in ${roots.size} roots (${System.currentTimeMillis() - started} ms), ${ScanLog.summary()}")
        roms.sortedWith(ORDER)
    }

    suspend fun import(uri: Uri): RomEntry = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: throw IOException("Unknown file name")
        if (name.substringAfterLast('.', "").lowercase() !in RomClassifier.candidateExtensions) {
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

    fun isImported(rom: RomEntry): Boolean = rom.file.parentFile?.path.let { it == paths.roms.path || it == paths.legacyRoms.path }

    fun iconFor(rom: RomEntry): File? = if (rom.identification?.hasIcon == true) icons.fileFor(rom.key) else null

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private companion object {
        const val TAG = "OmegaLibrary"
        const val SLOW_FILE_MS = 300L
        val ORDER = compareBy<RomEntry>({ it.system.ordinal }, { it.displayTitle.lowercase() })
    }
}

class UnsupportedRomException(val fileName: String) : Exception(fileName)
