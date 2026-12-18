package com.sinjunyoung.omega.ui.esde

import com.sinjunyoung.omega.esde.ThemeInstall
import com.sinjunyoung.omega.esde.ThemeSource
import com.sinjunyoung.omega.update.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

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

/**
 * GuiThemeDownloader without git: the themes list (ES-DE's themes-list repository, kept in `themes/themes-list` as there)
 * and each theme come as a zip archive of their default branch's newest commit, and a theme's folder keeps the commit it
 * came from ([ThemeInstall]) so selecting it again only downloads when there's something new.
 */
class ThemeDownloader(private val root: File) {
    val listDirectory = File(root, LIST_FOLDER)

    /** Downloads the themes list when its repository has a newer commit than the one kept; true when it was downloaded. */
    suspend fun updateList(onProgress: (Float) -> Unit): Boolean = withContext(Dispatchers.IO) {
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
    suspend fun install(entry: ThemeListEntry, onProgress: (Float) -> Unit): ThemeInstallResult = withContext(Dispatchers.IO) {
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
        val commits = JSONArray(Http.getText(source.latestCommitUrl))
        return commits.optJSONObject(0)?.optString(source.commitIdKey)?.takeIf { it.isNotEmpty() }
            ?: throw IOException("No commit for ${source.latestCommitUrl}")
    }

    /** Downloads [commit] of [source] into [destination]: unpacked next to it first, so a failed download leaves the old one. */
    private suspend fun replace(source: ThemeSource, commit: String, url: String, destination: File, onProgress: (Float) -> Unit) {
        root.mkdirs()
        val archive = File(root, ".${destination.name}.zip.part")
        val staging = File(root, ".${destination.name}.new")
        val old = File(root, ".${destination.name}.old")
        try {
            staging.deleteRecursively()
            Http.download(source.archiveUrl(commit), archive, onProgress)
            extract(archive, staging)
            ThemeInstall(url, commit).write(staging)
            old.deleteRecursively()
            if (destination.exists() && !destination.renameTo(old)) {
                throw IOException("Cannot replace ${destination.name}")
            }
            if (!staging.renameTo(destination)) {
                old.renameTo(destination)
                throw IOException("Cannot install ${destination.name}")
            }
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

    /** The archive's files without its top folder (`repo-<commit>/`). */
    private fun extract(archive: File, destination: File) {
        destination.mkdirs()
        val canonical = destination.canonicalFile
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val path = entry.name.replace('\\', '/').substringAfter('/', "")
                if (path.isEmpty()) {
                    continue
                }
                val target = File(canonical, path).canonicalFile
                if (!target.path.startsWith(canonical.path + File.separator)) {
                    throw IOException("Invalid entry ${entry.name}")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
        }
    }

    private companion object {
        const val LIST_FOLDER = "themes-list"
        const val LIST_FILE = "themes.json"
        const val LIST_URL = "https://gitlab.com/es-de/themes/themes-list.git"

        fun JSONArray?.strings(): List<String> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { value -> value.isNotEmpty() } }

        fun JSONArray?.objects(): List<JSONObject> =
            if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    }
}
