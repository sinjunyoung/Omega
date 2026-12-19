package com.sinjunyoung.omega.ui.esde

import android.util.Log
import com.sinjunyoung.omega.esde.ThemeInstall
import com.sinjunyoung.omega.library.ZipNames
import com.sinjunyoung.omega.esde.ThemeSource
import com.sinjunyoung.omega.update.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/** A screenshot of a themes.json entry: [image] is a path in the themes list folder. */
class ThemeScreenshot(val image: String, val caption: String)

/** One theme of themes.json, as GuiThemeDownloader::parseThemesList reads it. */
class ThemeListEntry(
    val name: String,
    val reponame: String,
    val url: String,
    val author: String,
    val newEntry: Boolean,
    val deprecated: Boolean,
    val variants: List<String>,
    val colorSchemes: List<String>,
    val aspectRatios: List<String>,
    val fontSizes: List<String>,
    val screenshots: List<ThemeScreenshot>,
) {
    val source: ThemeSource? = ThemeSource.parse(url)
}

/** What's in the themes folder for an entry (makeInventory). */
sealed interface ThemeState {
    data object NotInstalled : ThemeState

    /** Downloaded here, at [install]'s commit. */
    class Installed(val install: ThemeInstall) : ThemeState

    /** A folder the downloader didn't make: [folder] is `reponame`, or `reponame-main`/`-master` from a zip download. */
    class Manual(val folder: String) : ThemeState
}

enum class ThemeInstallResult { DOWNLOADED, UPDATED, UP_TO_DATE }

/** The two steps of a download: the archive coming in, then its files written out. */
enum class ThemeStep { DOWNLOAD, EXTRACT }

/**
 * Where a download is: [done] of [total] bytes ([total] 0 when the server didn't give the size, and in [ThemeStep.EXTRACT]
 * when the archive gave no sizes; then [files] of [fileCount] counts instead).
 */
class ThemeProgress(val step: ThemeStep, val done: Long, val total: Long, val files: Int = 0, val fileCount: Int = 0) {
    val fraction: Float?
        get() = when {
            total > 0 -> (done.toFloat() / total).coerceIn(0f, 1f)
            step == ThemeStep.EXTRACT && fileCount > 0 -> (files.toFloat() / fileCount).coerceIn(0f, 1f)
            else -> null
        }
}

/**
 * GuiThemeDownloader without git: the themes list (ES-DE's themes-list repository, kept in `themes/themes-list` as there)
 * and each theme come as a zip archive of their default branch's newest commit, and a theme's folder keeps the commit it
 * came from ([ThemeInstall]) so selecting it again only downloads when there's something new.
 */
class ThemeDownloader(private val root: File) {
    val listDirectory = File(root, LIST_FOLDER)

    /** Downloads the themes list when its repository has a newer commit than the one kept; true when it was downloaded. */
    suspend fun updateList(onProgress: (ThemeProgress) -> Unit): Boolean = withContext(Dispatchers.IO) {
        val source = ThemeSource.ThemesList
        val commit = latestCommit(source)
        val kept = ThemeInstall.read(listDirectory)
        if (kept?.commit == commit && File(listDirectory, LIST_FILE).isFile) {
            return@withContext false
        }
        replace(source, commit, LIST_URL, listDirectory, onProgress)
        true
    }

    val hasList: Boolean get() = File(listDirectory, LIST_FILE).isFile

    /** The themes (and on Android the themesAndroid ones) by name, as parseThemesList sorts them. */
    fun readList(): List<ThemeListEntry> {
        val document = JSONObject(File(listDirectory, LIST_FILE).readText())
        val entries = ArrayList<ThemeListEntry>()
        for (key in listOf("themes", "themesAndroid")) {
            val themes = document.optJSONArray(key) ?: continue
            for (i in 0 until themes.length()) {
                val theme = themes.optJSONObject(i) ?: continue
                val screenshots = theme.optJSONArray("screenshots").objects().mapNotNull { shot ->
                    val image = shot.optString("image")
                    val caption = shot.optString("caption")
                    if (image.isNotEmpty() && caption.isNotEmpty()) ThemeScreenshot(image, caption) else null
                }
                val reponame = theme.optString("reponame")
                if (reponame.isEmpty() || reponame.contains('/') || reponame.contains("..")) {
                    continue
                }
                entries += ThemeListEntry(
                    name = theme.optString("name"),
                    reponame = reponame,
                    url = theme.optString("url"),
                    author = theme.optString("author"),
                    newEntry = theme.optBoolean("newEntry"),
                    deprecated = theme.optBoolean("deprecated"),
                    variants = theme.optJSONArray("variants").strings(),
                    colorSchemes = theme.optJSONArray("colorSchemes").strings(),
                    aspectRatios = theme.optJSONArray("aspectRatios").strings(),
                    fontSizes = theme.optJSONArray("fontSizes").strings(),
                    screenshots = screenshots,
                )
            }
        }
        return entries.sortedBy { it.name.uppercase() }
    }

    fun screenshotFile(shot: ThemeScreenshot): File? =
        File(listDirectory, shot.image).takeIf { it.isFile && it.canonicalPath.startsWith(listDirectory.canonicalPath + File.separator) }

    fun state(entry: ThemeListEntry): ThemeState {
        for (suffix in listOf("-main", "-master")) {
            if (File(root, entry.reponame + suffix).isDirectory) {
                return ThemeState.Manual(entry.reponame + suffix)
            }
        }
        val directory = File(root, entry.reponame)
        if (!directory.isDirectory) {
            return ThemeState.NotInstalled
        }
        return ThemeInstall.read(directory)?.let { ThemeState.Installed(it) } ?: ThemeState.Manual(entry.reponame)
    }

    /**
     * Downloads [entry], or updates it when its repository has a newer commit. A folder put there by hand is renamed
     * `<folder>_DISABLED` first, as GuiThemeDownloader does before a fresh download.
     */
    suspend fun install(entry: ThemeListEntry, onProgress: (ThemeProgress) -> Unit): ThemeInstallResult = withContext(Dispatchers.IO) {
        val source = entry.source ?: throw IOException("Unsupported repository ${entry.url}")
        val state = state(entry)
        val commit = latestCommit(source)
        if (state is ThemeState.Installed && state.install.commit == commit) {
            return@withContext ThemeInstallResult.UP_TO_DATE
        }
        if (state is ThemeState.Manual) {
            disable(File(root, state.folder))
        }
        replace(source, commit, entry.url, File(root, entry.reponame), onProgress)
        if (state is ThemeState.Installed) ThemeInstallResult.UPDATED else ThemeInstallResult.DOWNLOADED
    }

    fun delete(entry: ThemeListEntry): Boolean {
        val directory = File(root, entry.reponame)
        return !directory.exists() || directory.deleteRecursively()
    }

    private fun latestCommit(source: ThemeSource): String {
        val started = System.nanoTime()
        val commits = JSONArray(Http.getText(source.latestCommitUrl))
        Log.i(TAG, "newest commit of ${source.latestCommitUrl} took ${ms(started, System.nanoTime())} ms")
        return commits.optJSONObject(0)?.optString(source.commitIdKey)?.takeIf { it.isNotEmpty() }
            ?: throw IOException("No commit for ${source.latestCommitUrl}")
    }

    /**
     * Downloads [commit] of [source] into [destination]: unpacked next to it first, so a failed download leaves the old one.
     * How long each step took goes to the log (OmegaTheme), to tell a slow server from slow writing.
     */
    private suspend fun replace(source: ThemeSource, commit: String, url: String, destination: File, onProgress: (ThemeProgress) -> Unit) {
        root.mkdirs()
        val archive = File(root, ".${destination.name}.zip.part")
        val staging = File(root, ".${destination.name}.new")
        val old = File(root, ".${destination.name}.old")
        val report = Throttled(onProgress)
        try {
            staging.deleteRecursively()
            val started = System.nanoTime()
            var firstByte = 0L
            var size = 0L
            report.send(ThemeProgress(ThemeStep.DOWNLOAD, 0, 0), force = true)
            Http.downloadBytes(source.archiveUrl(commit), archive) { received, total ->
                if (received > 0 && firstByte == 0L) {
                    firstByte = System.nanoTime()
                }
                size = received
                report.send(ThemeProgress(ThemeStep.DOWNLOAD, received, total))
            }
            val downloaded = System.nanoTime()
            Log.i(
                TAG,
                "${destination.name}: downloaded ${mb(size)} MB in ${ms(started, downloaded)} ms " +
                    "(first byte after ${if (firstByte == 0L) "-" else ms(started, firstByte).toString()} ms, " +
                    "${speed(size, started, downloaded)} MB/s)",
            )
            val written = extract(archive, staging, report)
            val extracted = System.nanoTime()
            Log.i(
                TAG,
                "${destination.name}: unpacked ${written.first} files, ${mb(written.second)} MB in ${ms(downloaded, extracted)} ms " +
                    "(${speed(written.second, downloaded, extracted)} MB/s)",
            )
            ThemeInstall(url, commit).write(staging)
            old.deleteRecursively()
            if (destination.exists() && !destination.renameTo(old)) {
                throw IOException("Cannot replace ${destination.name}")
            }
            if (!staging.renameTo(destination)) {
                old.renameTo(destination)
                throw IOException("Cannot install ${destination.name}")
            }
            Log.i(TAG, "${destination.name}: installed in ${ms(extracted, System.nanoTime())} ms more")
        } finally {
            archive.delete()
            staging.deleteRecursively()
            old.deleteRecursively()
        }
    }

    private fun disable(directory: File) {
        if (!directory.exists()) {
            return
        }
        var target = File(root, "${directory.name}_DISABLED")
        var number = 2
        while (target.exists()) {
            target = File(root, "${directory.name}_DISABLED$number")
            number++
        }
        if (!directory.renameTo(target)) {
            throw IOException("Cannot rename ${directory.name}")
        }
    }

    /**
     * The archive's files without its top folder (`repo-<commit>/`). The total comes from the central directory first
     * ([ZipNames]), so the progress is of the bytes written; files and bytes written are returned.
     */
    private suspend fun extract(archive: File, destination: File, report: Throttled): Pair<Int, Long> {
        val listed = runCatching { ZipNames.items(archive).filterNot { it.isDirectory } }.getOrDefault(emptyList())
        val totalBytes = listed.sumOf { it.size.coerceAtLeast(0L) }
        val fileCount = listed.size
        destination.mkdirs()
        var files = 0
        var written = 0L
        // Folders made so far: mkdirs asks the storage about every parent each time, and on /Omega each ask goes
        // through FUSE.
        val folders = HashSet<String>()
        report.send(ThemeProgress(ThemeStep.EXTRACT, 0, totalBytes, 0, fileCount), force = true)
        val buffer = ByteArray(COPY_BUFFER)
        ZipInputStream(archive.inputStream().buffered(COPY_BUFFER)).use { zip ->
            while (true) {
                coroutineContext.ensureActive()
                val entry = zip.nextEntry ?: break
                val path = entry.name.replace('\\', '/').substringAfter('/', "").trimEnd('/')
                if (path.isEmpty()) {
                    continue
                }
                // Checked on the name rather than with canonicalFile, which looks up every folder of the path on the
                // storage for every file.
                val parts = path.split('/')
                if (parts.any { it.isEmpty() || it == "." || it == ".." }) {
                    throw IOException("Invalid entry ${entry.name}")
                }
                val target = File(destination, path)
                if (entry.isDirectory) {
                    if (folders.add(path)) {
                        target.mkdirs()
                    }
                    continue
                }
                val parent = path.substringBeforeLast('/', "")
                if (parent.isNotEmpty() && folders.add(parent)) {
                    target.parentFile?.mkdirs()
                }
                // ZipInputStream inflates 512 bytes of the archive at a time, so each read gives about that much:
                // written straight out, that is a write per 512 bytes, each a round trip through FUSE on /Omega.
                BufferedOutputStream(FileOutputStream(target), WRITE_BUFFER).use { output ->
                    while (true) {
                        val read = zip.read(buffer)
                        if (read < 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        written += read
                        report.send(ThemeProgress(ThemeStep.EXTRACT, written, totalBytes, files, fileCount))
                    }
                }
                files++
                report.send(ThemeProgress(ThemeStep.EXTRACT, written, totalBytes, files, fileCount))
            }
        }
        report.send(ThemeProgress(ThemeStep.EXTRACT, written, maxOf(totalBytes, written), files, maxOf(fileCount, files)), force = true)
        return files to written
    }

    /** Passes progress on at most every [INTERVAL_MS], so a fast stream doesn't redraw the screen for every block. */
    private class Throttled(private val onProgress: (ThemeProgress) -> Unit) {
        private var last = 0L

        fun send(progress: ThemeProgress, force: Boolean = false) {
            val now = System.nanoTime()
            if (force || now - last >= INTERVAL_MS * 1_000_000L) {
                last = now
                onProgress(progress)
            }
        }

        private companion object {
            const val INTERVAL_MS = 100L
        }
    }

    private companion object {
        const val LIST_FOLDER = "themes-list"
        const val LIST_FILE = "themes.json"
        const val LIST_URL = "https://gitlab.com/es-de/themes/themes-list.git"
        const val TAG = "OmegaTheme"
        const val COPY_BUFFER = 256 * 1024
        const val WRITE_BUFFER = 1024 * 1024

        fun ms(from: Long, to: Long): Long = (to - from) / 1_000_000L

        fun mb(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.1f", bytes / 1_048_576.0)

        fun speed(bytes: Long, from: Long, to: Long): String =
            String.format(java.util.Locale.ROOT, "%.2f", bytes / 1_048_576.0 / ((to - from).coerceAtLeast(1L) / 1e9))

        fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotEmpty() } }

        fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    }
}
