package com.sinjunyoung.omega.shader

import android.content.Context
import com.sinjunyoung.omega.update.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

data class ShaderEntry(val name: String, val path: String, val folder: Boolean)

class ShaderPack(context: Context) {
    private val base = File(context.applicationContext.filesDir, "shaders").apply { mkdirs() }
    val root: File = File(base, PACK)
    private val versionFile = File(base, "$PACK.version")

    val installed: Boolean get() = root.isDirectory && versionFile.isFile

    val installedVersion: String? get() = versionFile.takeIf { it.isFile }?.readText()?.trim()?.ifEmpty { null }

    fun remoteVersion(): String = JSONObject(Http.getText(COMMIT_URL)).getString("sha").ifEmpty { throw IOException("Empty shader pack version") }

    suspend fun install(version: String, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val archive = File(base, "download.zip.part")
        val staging = File(base, "$PACK.new")
        val old = File(base, "$PACK.old")
        try {
            staging.deleteRecursively()
            Http.download("$ARCHIVE_URL$version.zip", archive, onProgress)
            extract(archive, staging)
            if (!File(staging, "stock.glsl").isFile) {
                throw IOException("The shader pack is incomplete")
            }
            old.deleteRecursively()
            if (root.exists() && !root.renameTo(old)) {
                throw IOException("Cannot replace the shader pack")
            }
            if (!staging.renameTo(root)) {
                old.renameTo(root)
                throw IOException("Cannot install the shader pack")
            }
            versionFile.writeText(version)
        } finally {
            archive.delete()
            staging.deleteRecursively()
            old.deleteRecursively()
        }
    }

    fun list(path: String): List<ShaderEntry> {
        val directory = fileOf(path)
        val children = directory.listFiles() ?: return emptyList()
        val folders = children.filter { it.isDirectory && it.name !in HIDDEN && containsPresets(it) }
            .sortedBy { it.name.lowercase() }
            .map { ShaderEntry(it.name, relative(it), folder = true) }
        val presets = children.filter { it.isFile && it.extension.equals("glslp", ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .map { ShaderEntry(it.nameWithoutExtension, relative(it), folder = false) }
        return folders + presets
    }

    fun featured(): List<ShaderEntry> = FEATURED.mapNotNull { path ->
        fileOf(path).takeIf { it.isFile }?.let { ShaderEntry(it.nameWithoutExtension, path, folder = false) }
    }

    fun exists(path: String): Boolean = fileOf(path).isFile

    fun fileOf(path: String): File = if (path.isEmpty()) root else File(root, path)

    private fun relative(file: File): String = file.relativeTo(root).path.replace(File.separatorChar, '/')

    private fun containsPresets(directory: File): Boolean =
        directory.walkTopDown().maxDepth(4).any { it.isFile && it.extension.equals("glslp", ignoreCase = true) }

    private fun extract(archive: File, destination: File) {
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

    companion object {
        private const val PACK = "glsl"
        private const val COMMIT_URL = "https://api.github.com/repos/libretro/glsl-shaders/commits/master"
        private const val ARCHIVE_URL = "https://github.com/libretro/glsl-shaders/archive/"
        private val HIDDEN = setOf("shaders", "resources", "res", "src", "include", "textures", "png", "LUT", "luts")
        private val FEATURED = listOf(
            "crt/crt-geom.glslp",
            "crt/crt-easymode.glslp",
            "crt/crt-lottes.glslp",
            "crt/crt-royale.glslp",
            "scanlines/scanline.glslp",
            "handheld/lcd-grid-v2.glslp",
            "handheld/gameboy.glslp",
            "xbrz/xbrz-freescale.glslp",
            "interpolation/sharp-bilinear-simple.glslp",
            "pixel-art-scaling/pixel_aa.glslp",
        )
    }
}
