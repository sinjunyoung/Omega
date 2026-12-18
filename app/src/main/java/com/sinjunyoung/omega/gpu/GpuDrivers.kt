package com.sinjunyoung.omega.gpu

import android.content.Context
import android.os.Build
import android.util.Log
import com.sinjunyoung.omega.core.libretro.LibretroGpu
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
    /** The GPU family the driver was downloaded for; null for a driver added from a file. */
    val vendor: GpuVendor?,
)

data class RemoteGpuDriver(val name: String, val published: String, val url: String, val size: Long, val vendor: GpuVendor)

/**
 * The GPU families that take a custom Vulkan driver, each with the releases it is downloaded from.
 * Adreno drivers (Turnip and Qualcomm builds) need the KGSL kernel driver, MaliSX2 needs Arm's kbase.
 */
enum class GpuVendor(val label: String, val repository: String, val vulkanVendorId: Int, val deviceNode: String) {
    Adreno("Adreno", "K11MCH1/AdrenoToolsDrivers", 0x5143, "/dev/kgsl-3d0"),
    Mali("Mali", "bmdhacks/malisx2", 0x13B5, "/dev/mali0"),
}

/** The device's GPU: its family, if it takes a custom driver, and the name the system driver gives it. */
data class DeviceGpu(val vendor: GpuVendor?, val name: String?) {
    /** MaliSX2 serves Mesa architectures v7 and v9 to v12; Midgard, G71/G72 and newer parts are left out. */
    val maliSupported: Boolean
        get() {
            val gpu = name ?: return true
            val model = MALI_MODEL.find(gpu)?.groupValues?.get(1) ?: return false
            return model.toInt() in MALI_MODELS
        }

    companion object {
        private val MALI_MODEL = Regex("""G(\d+)""")
        private val MALI_MODELS = setOf(31, 51, 52, 76, 57, 68, 77, 78, 310, 510, 610, 710, 615, 715, 620, 720)
    }
}

class GpuDrivers(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "gpu_drivers").apply { mkdirs() }

    val device: DeviceGpu get() = deviceGpu

    val supported: Boolean
        get() = "arm64-v8a" in Build.SUPPORTED_ABIS && when (device.vendor) {
            GpuVendor.Adreno -> true
            GpuVendor.Mali -> device.maliSupported
            null -> false
        }

    val hookDirectory: String get() = app.applicationInfo.nativeLibraryDir

    val tempDirectory: String get() = File(app.codeCacheDir, "adrenotools").path

    fun installed(): List<GpuDriver> =
        root.listFiles()?.filter { it.isDirectory }?.mapNotNull(::read)?.sortedBy { it.name.lowercase() }.orEmpty()

    /** Installed drivers this device can run: its own family, and any added from a file. */
    fun usable(): List<GpuDriver> = installed().filter { it.vendor == null || it.vendor == device.vendor }

    fun byId(id: String): GpuDriver? = File(root, id).takeIf { it.isDirectory }?.let(::read)

    suspend fun install(input: InputStream, fallbackName: String, vendor: GpuVendor? = null): GpuDriver = withContext(Dispatchers.IO) {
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
            if (vendor != null) {
                json.put(VENDOR_KEY, vendor.name)
            }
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

    /** The downloadable drivers for [vendor], newest release first; Adreno when the device takes none. */
    fun remote(vendor: GpuVendor = device.vendor ?: GpuVendor.Adreno): List<RemoteGpuDriver> {
        val releases = JSONArray(Http.getText("https://api.github.com/repos/${vendor.repository}/releases?per_page=20"))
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
                            vendor = vendor,
                        )
                    }
            }
    }

    suspend fun download(remote: RemoteGpuDriver, onProgress: (Float) -> Unit): GpuDriver = withContext(Dispatchers.IO) {
        val archive = File(app.cacheDir, "gpu-driver.zip")
        try {
            Http.download(remote.url, archive, onProgress)
            install(archive.inputStream(), remote.name, remote.vendor)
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
            vendor = GpuVendor.entries.firstOrNull { it.name == meta.optString(VENDOR_KEY) },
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

    private companion object {
        const val META = "meta.json"
        const val VENDOR_KEY = "omegaVendor"

        /** Asked once a run: the system Vulkan driver first, then the kernel GPU device, then the SoC maker. */
        val deviceGpu: DeviceGpu by lazy {
            val reported = runCatching { LibretroGpu.systemGpu() }.getOrNull()
            val vendorId = reported?.substringBefore('|')?.toLongOrNull()?.toInt()
            val name = reported?.substringAfter('|', "")?.takeIf { it.isNotBlank() }
            val vendor = GpuVendor.entries.firstOrNull { it.vulkanVendorId == vendorId }
                ?: GpuVendor.entries.firstOrNull { runCatching { File(it.deviceNode).exists() }.getOrDefault(false) }
                ?: GpuVendor.Adreno.takeIf { isQualcomm() }
            DeviceGpu(vendor, name).also { Log.i("OmegaGpu", "Device GPU: ${it.vendor ?: "other"} ${it.name.orEmpty()} (reported $reported)") }
        }

        fun isQualcomm(): Boolean {
            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else ""
            val hints = listOf(soc, Build.HARDWARE, Build.BOARD).joinToString(" ").lowercase()
            return listOf("qti", "qualcomm", "qcom").any { it in hints }
        }
    }
}
