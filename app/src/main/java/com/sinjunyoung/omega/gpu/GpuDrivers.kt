package com.sinjunyoung.omega.gpu

import android.content.Context
import android.os.Build
import com.sinjunyoung.omega.update.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class GpuDriver(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val libraryName: String,
    val directory: File,
)

data class RemoteGpuDriver(val name: String, val published: String, val url: String, val size: Long)

class GpuDrivers(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "gpu_drivers").apply { mkdirs() }

    val supported: Boolean
        get() = "arm64-v8a" in Build.SUPPORTED_ABIS && isQualcomm()

    val hookDirectory: String get() = app.applicationInfo.nativeLibraryDir

    val tempDirectory: String get() = File(app.codeCacheDir, "adrenotools").path

    fun installed(): List<GpuDriver> =
        root.listFiles()?.filter { it.isDirectory }?.mapNotNull(::read)?.sortedBy { it.name.lowercase() }.orEmpty()

    fun byId(id: String): GpuDriver? = File(root, id).takeIf { it.isDirectory }?.let(::read)

    suspend fun install(input: InputStream, fallbackName: String): GpuDriver = withContext(Dispatchers.IO) {
        val staging = File(root, ".staging").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            input.use { extract(it, staging) }
            val meta = File(staging, META).takeIf { it.isFile }?.let { JSONObject(it.readText()) }
            val library = meta?.optString("libraryName")?.takeIf { File(staging, it).isFile }
                ?: staging.listFiles()?.firstOrNull { it.isFile && it.name.endsWith(".so") }?.name
                ?: throw IOException("No driver library in $fallbackName")
            val name = meta?.optString("name")?.takeIf { it.isNotBlank() } ?: fallbackName.substringBeforeLast('.')
            val json = (meta ?: JSONObject()).put("name", name).put("libraryName", library)
            File(staging, META).writeText(json.toString())
            val id = idFor(name, library)
            val target = File(root, id)
            target.deleteRecursively()
            if (!staging.renameTo(target)) {
                throw IOException("Cannot install $name")
            }
            read(target) ?: throw IOException("Cannot read $name")
        } finally {
            staging.deleteRecursively()
        }
    }

    fun delete(driver: GpuDriver) {
        driver.directory.deleteRecursively()
    }

    fun remote(): List<RemoteGpuDriver> {
        val releases = JSONArray(Http.getText(RELEASES_URL))
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { !it.optBoolean("draft") }
            .flatMap { release ->
                val assets = release.optJSONArray("assets") ?: return@flatMap emptyList()
                (0 until assets.length()).map { assets.getJSONObject(it) }
                    .filter { it.optString("name").endsWith(".zip", ignoreCase = true) }
                    .map { asset ->
                        RemoteGpuDriver(
                            name = asset.optString("name").removeSuffix(".zip"),
                            published = release.optString("published_at").take(10),
                            url = asset.optString("browser_download_url"),
                            size = asset.optLong("size"),
                        )
                    }
            }
    }

    suspend fun download(remote: RemoteGpuDriver, onProgress: (Float) -> Unit): GpuDriver = withContext(Dispatchers.IO) {
        val archive = File(app.cacheDir, "gpu-driver.zip")
        try {
            Http.download(remote.url, archive, onProgress)
            install(archive.inputStream(), remote.name)
        } finally {
            archive.delete()
        }
    }

    private fun read(directory: File): GpuDriver? {
        val meta = File(directory, META).takeIf { it.isFile }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: return null
        val library = meta.optString("libraryName").takeIf { it.isNotBlank() && File(directory, it).isFile } ?: return null
        return GpuDriver(
            id = directory.name,
            name = meta.optString("name").ifBlank { directory.name },
            description = meta.optString("description"),
            version = meta.optString("driverVersion"),
            libraryName = library,
            directory = directory,
        )
    }

    private fun extract(input: InputStream, destination: File) {
        val canonical = destination.canonicalFile
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    continue
                }
                val name = entry.name.replace('\\', '/').substringAfterLast('/')
                if (name.isEmpty()) {
                    continue
                }
                val target = File(canonical, name).canonicalFile
                if (target.parentFile != canonical) {
                    throw IOException("Invalid entry ${entry.name}")
                }
                target.outputStream().use { zip.copyTo(it) }
            }
        }
    }

    private fun idFor(name: String, library: String): String {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "driver" }
        val digest = MessageDigest.getInstance("SHA-1").digest("$name|$library".toByteArray()).joinToString("") { "%02x".format(it) }.take(8)
        return "$slug-$digest"
    }

    private fun isQualcomm(): Boolean {
        val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else ""
        val hints = listOf(soc, Build.HARDWARE, Build.BOARD).joinToString(" ").lowercase()
        return listOf("qti", "qualcomm", "qcom").any { it in hints }
    }

    private companion object {
        const val META = "meta.json"
        const val RELEASES_URL = "https://api.github.com/repos/K11MCH1/AdrenoToolsDrivers/releases?per_page=20"
    }
}
