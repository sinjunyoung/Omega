package com.sinjunyoung.omega.core.download

import android.os.Build
import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.CoreSource
import com.sinjunyoung.omega.core.SystemDownload
import com.sinjunyoung.omega.update.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

data class RemoteCore(val version: String, val publishedAt: Long)

class CoreDownloader(private val paths: AppPaths) {
    // onSystemFiles: the core is there and its firmware (system files) is downloaded next, its progress
    // starting over on onProgress, so that the screen tells the two downloads apart
    suspend fun ensure(source: CoreSource, onProgress: (Float) -> Unit, onSystemFiles: () -> Unit = {}): File {
        coreFile(source).takeIf { it.isFile && hasSystemAsset(source) }?.let { return it }
        return lockFor(source).withLock {
            val core = coreFile(source).takeIf { it.isFile } ?: run {
                val remote = withContext(Dispatchers.IO) { remoteVersions(listOf(source))[source]?.version }
                download(source, onProgress, remote)
            }
            if (!hasSystemAsset(source)) {
                onSystemFiles()
                downloadSystemFiles(source, onProgress)
                downloadSystemAsset(source, onProgress)
            }
            core
        }
    }

    private fun hasSystemAsset(source: CoreSource): Boolean {
        if (missingSystemDownloads(source).isNotEmpty()) {
            return false
        }
        val asset = (source as? CoreSource.Libretro)?.systemAsset ?: return true
        return systemAssetMarker(asset).isFile
    }

    private fun missingSystemDownloads(source: CoreSource): List<SystemDownload> =
        (source as? CoreSource.Omega)?.systemDownloads.orEmpty().filter { !File(paths.system, it.path).isFile }

    private suspend fun downloadSystemFiles(source: CoreSource, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val missing = missingSystemDownloads(source)
        missing.forEachIndexed { index, download ->
            val target = File(paths.system, download.path)
            val partial = File(target.parentFile, "${target.name}.part")
            Log.i(TAG, "Downloading system file ${download.path}")
            try {
                Http.download(download.url, partial) { onProgress((index + it) / missing.size) }
                if (!partial.renameTo(target)) {
                    throw IOException("Could not move ${partial.path} to ${target.path}")
                }
            } finally {
                partial.delete()
            }
        }
    }

    private fun systemAssetMarker(asset: String): File = File(paths.system, ".${asset.substringBeforeLast('.')}.installed")

    private suspend fun downloadSystemAsset(source: CoreSource, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val asset = (source as? CoreSource.Libretro)?.systemAsset ?: return@withContext
        val archive = File(paths.cores, "$asset.part")
        val systemRoot = paths.system.canonicalFile
        Log.i(TAG, "Downloading system files $asset")
        try {
            Http.download("$ASSETS_URL${asset.replace(" ", "%20")}", archive, onProgress)
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) {
                        continue
                    }
                    val target = File(systemRoot, entry.name.replace('\\', '/')).canonicalFile
                    if (!target.path.startsWith(systemRoot.path + File.separator)) {
                        throw IOException("Invalid entry ${entry.name}")
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zip.copyTo(it) }
                }
            }
            systemAssetMarker(asset).writeText(System.currentTimeMillis().toString())
        } finally {
            archive.delete()
        }
    }

    fun isInstalled(source: CoreSource): Boolean = coreFile(source).isFile

    fun hasBackup(source: CoreSource): Boolean = backupFile(source).isFile

    fun remoteVersions(sources: Collection<CoreSource>): Map<CoreSource, RemoteCore> {
        val result = mutableMapOf<CoreSource, RemoteCore>()
        if (sources.any { it is CoreSource.Libretro }) {
            val index = runCatching { libretroIndex() }.onFailure { Log.w(TAG, "Cannot read the buildbot index: ${it.message}") }.getOrNull()
            if (index != null) {
                sources.filterIsInstance<CoreSource.Libretro>().forEach { source ->
                    index["${source.libraryName}.zip"]?.let { result[source] = it }
                }
            }
        }
        if (sources.any { it is CoreSource.Omega }) {
            val assets = runCatching { omegaAssets() }.onFailure { Log.w(TAG, "Cannot read the cores release: ${it.message}") }.getOrNull()
            if (assets != null) {
                sources.filterIsInstance<CoreSource.Omega>().forEach { source ->
                    assets["${deviceAbi}_${source.libraryName}.zip"]?.let { result[source] = it }
                }
            }
        }
        return result
    }

    fun isOutdated(source: CoreSource, remote: RemoteCore): Boolean {
        val manifest = readManifest(source) ?: return true
        val installed = manifest.optString(REMOTE_KEY).takeIf { it.isNotEmpty() }
        if (installed != null) {
            return installed != remote.version
        }
        return remote.publishedAt > manifest.optLong("installedAt")
    }

    suspend fun update(source: CoreSource, remote: RemoteCore?, onProgress: (Float) -> Unit): File =
        lockFor(source).withLock { download(source, onProgress, remote?.version) }

    fun rollback(source: CoreSource, remote: RemoteCore?): Boolean {
        val backup = backupFile(source)
        if (!backup.isFile) {
            return false
        }
        val target = coreFile(source)
        val temp = File(paths.cores, "${source.libraryName}.new")
        backup.copyTo(temp, overwrite = true)
        if (target.isFile) {
            target.copyTo(backup, overwrite = true)
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            return false
        }
        writeManifest(source, sha256(target), "rollback", remote?.version ?: readManifest(source)?.optString(REMOTE_KEY))
        return true
    }

    private suspend fun download(source: CoreSource, onProgress: (Float) -> Unit, remote: String?): File = withContext(Dispatchers.IO) {
        val url = downloadUrl(source)
        val archive = File(paths.cores, "${source.libraryName}.zip.part")
        val extracted = File(paths.cores, "${source.libraryName}.new")

        Log.i(TAG, "Downloading $url")
        try {
            Http.download(url, archive, onProgress)
            extract(archive, source.libraryName, extracted)

            val target = coreFile(source)
            if (target.isFile) {
                target.copyTo(backupFile(source), overwrite = true)
            }
            if (!extracted.renameTo(target)) {
                throw IOException("Failed to install ${source.libraryName}")
            }
            writeManifest(source, sha256(target), url, remote)
            Log.i(TAG, "Installed ${source.libraryName} (${target.length()} bytes)")
            target
        } finally {
            archive.delete()
            extracted.delete()
        }
    }

    private fun libretroIndex(): Map<String, RemoteCore> {
        val text = Http.getText("$BUILDBOT_URL$deviceAbi/.index-extended")
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return text.lineSequence().mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size < 3) {
                return@mapNotNull null
            }
            val date = runCatching { format.parse(parts[0])?.time }.getOrNull() ?: return@mapNotNull null
            parts[2] to RemoteCore("${parts[0]} ${parts[1]}", date + DAY_MS)
        }.toMap()
    }

    private fun omegaAssets(): Map<String, RemoteCore> {
        val assets: JSONArray = JSONObject(Http.getText(RELEASE_API_URL)).getJSONArray("assets")
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return (0 until assets.length()).map { assets.getJSONObject(it) }.mapNotNull { asset ->
            val name = asset.optString("name").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val updated = asset.optString("updated_at").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val time = runCatching { format.parse(updated)?.time }.getOrNull() ?: 0L
            name to RemoteCore(updated, time)
        }.toMap()
    }

    private fun extract(archive: File, libraryName: String, destination: File) {
        var found = false
        val systemRoot = paths.system.canonicalFile
        ZipInputStream(archive.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    continue
                }
                val path = entry.name.replace('\\', '/')
                val name = path.substringAfterLast('/')
                when {
                    path.startsWith(SYSTEM_PREFIX) -> {
                        val target = File(systemRoot, path.removePrefix(SYSTEM_PREFIX)).canonicalFile
                        if (!target.path.startsWith(systemRoot.path + File.separator)) {
                            throw IOException("Invalid entry ${entry.name}")
                        }
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zip.copyTo(it) }
                    }
                    !found && (name == libraryName || name.endsWith(".so")) -> {
                        destination.outputStream().use { zip.copyTo(it) }
                        found = true
                    }
                }
            }
        }
        if (!found) {
            throw IOException("$libraryName not found in archive")
        }
    }

    private fun readManifest(source: CoreSource): JSONObject? {
        val file = manifestFile(source)
        return if (file.isFile) runCatching { JSONObject(file.readText()) }.getOrNull() else null
    }

    private fun writeManifest(source: CoreSource, sha256: String, origin: String, remote: String?) {
        val json = JSONObject()
            .put("sha256", sha256)
            .put("origin", origin)
            .put("installedAt", System.currentTimeMillis())
        if (!remote.isNullOrEmpty()) {
            json.put(REMOTE_KEY, remote)
        }
        manifestFile(source).writeText(json.toString())
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) {
                    break
                }
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun downloadUrl(source: CoreSource): String = when (source) {
        is CoreSource.Libretro -> "$BUILDBOT_URL$deviceAbi/${source.libraryName}.zip"
        is CoreSource.Omega -> "$OMEGA_CORES_URL${deviceAbi}_${source.libraryName}.zip"
    }

    private fun lockFor(source: CoreSource): Mutex = locks.getOrPut(source.libraryName) { Mutex() }

    private fun coreFile(source: CoreSource): File = File(paths.cores, source.libraryName)

    private fun backupFile(source: CoreSource): File = File(paths.coreBackups, source.libraryName)

    private fun manifestFile(source: CoreSource): File = File(paths.cores, "${source.libraryName}.json")

    companion object {
        private const val TAG = "OmegaCores"
        private val locks = ConcurrentHashMap<String, Mutex>()
        private const val SYSTEM_PREFIX = "system/"
        private const val BUILDBOT_URL = "https://buildbot.libretro.com/nightly/android/latest/"
        private const val ASSETS_URL = "https://buildbot.libretro.com/assets/system/"
        private const val OMEGA_CORES_URL = "https://github.com/sinjunyoung/Omega/releases/download/cores/"
        private const val RELEASE_API_URL = "https://api.github.com/repos/sinjunyoung/Omega/releases/tags/cores"
        private const val REMOTE_KEY = "remoteUpdatedAt"
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val SUPPORTED_ABIS = listOf("arm64-v8a", "x86_64")

        private val deviceAbi: String
            get() = Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED_ABIS } ?: SUPPORTED_ABIS.first()
    }
}
