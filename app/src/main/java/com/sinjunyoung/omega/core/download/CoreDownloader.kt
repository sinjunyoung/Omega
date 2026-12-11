package com.sinjunyoung.omega.core.download

import android.os.Build
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.CoreSource
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

class CoreDownloader(private val paths: AppPaths) {
    suspend fun ensure(source: CoreSource, onProgress: (Float) -> Unit): File {
        val remote = if (source is CoreSource.Omega) withContext(Dispatchers.IO) { remoteVersion(source) } else null
        coreFile(source).takeIf { it.isFile && !isOutdated(source, remote) }?.let { return it }
        return lockFor(source).withLock {
            val current = coreFile(source).takeIf { it.isFile }
            if (current != null && !isOutdated(source, remote)) {
                return@withLock current
            }
            try {
                download(source, onProgress, remote)
            } catch (e: IOException) {
                if (current != null && current.isFile) {
                    Log.w(TAG, "Keeping the installed ${source.libraryName}: ${e.message}")
                    current
                } else {
                    throw e
                }
            }
        }
    }

    private fun isOutdated(source: CoreSource, remote: String?): Boolean {
        if (remote == null) {
            return false
        }
        val file = manifestFile(source)
        val installed = if (file.isFile) runCatching { JSONObject(file.readText()).optString(REMOTE_KEY) }.getOrNull() else null
        return installed != remote
    }

    private fun remoteVersion(source: CoreSource.Omega): String? {
        val name = "${deviceAbi}_${source.libraryName}.zip"
        val now = System.currentTimeMillis()
        remoteCache[name]?.takeIf { now - it.first < REMOTE_CACHE_MS }?.let { return it.second }
        val version = try {
            val connection = URL(RELEASE_API_URL).openConnection() as HttpURLConnection
            connection.connectTimeout = REMOTE_TIMEOUT_MS
            connection.readTimeout = REMOTE_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    null
                } else {
                    val assets = JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONArray("assets")
                    (0 until assets.length()).map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name") == name }
                        ?.optString("updated_at")
                        ?.takeIf { it.isNotEmpty() }
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot check $name: ${e.message}")
            null
        }
        if (version != null) {
            remoteCache[name] = now to version
        }
        return version
    }

    fun isInstalled(source: CoreSource): Boolean = coreFile(source).isFile

    suspend fun update(source: CoreSource, onProgress: (Float) -> Unit): File = download(source, onProgress, null)

    fun rollback(source: CoreSource): Boolean {
        val backup = File(paths.coreBackups, source.libraryName)
        if (!backup.isFile) {
            return false
        }
        backup.copyTo(coreFile(source), overwrite = true)
        writeManifest(source, sha256(coreFile(source)), "rollback")
        return true
    }

    fun installedManifest(source: CoreSource): CoreManifest? {
        val file = manifestFile(source)
        if (!file.isFile) {
            return null
        }
        val json = JSONObject(file.readText())
        return CoreManifest(
            libraryName = source.libraryName,
            sha256 = json.getString("sha256"),
            origin = json.getString("origin"),
            installedAt = json.getLong("installedAt"),
        )
    }

    private suspend fun download(source: CoreSource, onProgress: (Float) -> Unit, remote: String?): File = withContext(Dispatchers.IO) {
        val url = downloadUrl(source)
        val archive = File(paths.cores, "${source.libraryName}.zip.part")
        val extracted = File(paths.cores, "${source.libraryName}.new")

        Log.i(TAG, "Downloading $url")
        try {
            fetchWithRetry(url, archive, onProgress)
            extract(archive, source.libraryName, extracted)

            val target = coreFile(source)
            if (target.isFile) {
                target.copyTo(File(paths.coreBackups, source.libraryName), overwrite = true)
                target.delete()
            }
            if (!extracted.renameTo(target)) {
                throw IOException("Failed to install ${source.libraryName}")
            }
            writeManifest(source, sha256(target), url.toString(), remote)
            Log.i(TAG, "Installed ${source.libraryName} (${target.length()} bytes)")
            target
        } finally {
            archive.delete()
            extracted.delete()
        }
    }

    private suspend fun fetchWithRetry(url: URL, destination: File, onProgress: (Float) -> Unit) {
        var lastError: IOException? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            try {
                fetch(url, destination, onProgress)
                return
            } catch (e: IOException) {
                lastError = e
                Log.w(TAG, "Download attempt ${attempt + 1} failed: ${e.message}")
                delay(RETRY_DELAY_MS * (attempt + 1))
            }
        }
        throw lastError ?: IOException("Download failed: $url")
    }

    private suspend fun fetch(url: URL, destination: File, onProgress: (Float) -> Unit) {
        val connection = url.openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("HTTP ${connection.responseCode} for $url")
            }
            val total = connection.contentLengthLong
            var received = 0L
            connection.inputStream.use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) {
                            break
                        }
                        output.write(buffer, 0, read)
                        received += read
                        if (total > 0) {
                            onProgress(received.toFloat() / total)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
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

    private fun writeManifest(source: CoreSource, sha256: String, origin: String, remote: String? = null) {
        val json = JSONObject()
            .put("sha256", sha256)
            .put("origin", origin)
            .put("installedAt", System.currentTimeMillis())
        if (remote != null) {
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

    private fun downloadUrl(source: CoreSource): URL = when (source) {
        is CoreSource.Libretro -> URL("$BUILDBOT_URL$deviceAbi/${source.libraryName}.zip")
        is CoreSource.Omega -> URL("$OMEGA_CORES_URL${deviceAbi}_${source.libraryName}.zip")
    }

    private fun lockFor(source: CoreSource): Mutex = locks.getOrPut(source.libraryName) { Mutex() }

    private fun coreFile(source: CoreSource): File = File(paths.cores, source.libraryName)

    private fun manifestFile(source: CoreSource): File = File(paths.cores, "${source.libraryName}.json")

    companion object {
        private const val TAG = "OmegaCores"
        private val locks = ConcurrentHashMap<String, Mutex>()
        private const val SYSTEM_PREFIX = "system/"
        private const val MAX_ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 2_000L
        private const val BUILDBOT_URL = "https://buildbot.libretro.com/nightly/android/latest/"
        private const val OMEGA_CORES_URL = "https://github.com/sinjunyoung/Omega/releases/download/cores/"
        private const val RELEASE_API_URL = "https://api.github.com/repos/sinjunyoung/Omega/releases/tags/cores"
        private const val REMOTE_KEY = "remoteUpdatedAt"
        private const val REMOTE_TIMEOUT_MS = 5_000
        private const val REMOTE_CACHE_MS = 10 * 60 * 1000L
        private val remoteCache = ConcurrentHashMap<String, Pair<Long, String>>()
        private val SUPPORTED_ABIS = listOf("arm64-v8a", "x86_64")

        private val deviceAbi: String
            get() = Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED_ABIS } ?: SUPPORTED_ABIS.first()
    }
}
