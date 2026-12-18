package com.sinjunyoung.omega.thumbnail

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.IconStore
import com.sinjunyoung.omega.library.RomEntry
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL

class ThumbnailStore(private val directory: File) {
    fun fileFor(system: GameSystem, thumb: String): File =
        File(File(directory, system.name).apply { mkdirs() }, "${IconStore.hash(thumb)}.webp")

    fun fileFor(rom: RomEntry): File? = rom.info?.thumb?.let { fileFor(rom.system, it) }

    fun needsDownload(rom: RomEntry): Boolean {
        val target = fileFor(rom) ?: return false
        if (target.isFile) {
            return false
        }
        val miss = missMarker(target)
        return !miss.isFile || System.currentTimeMillis() - miss.lastModified() > RETRY_AFTER_MS
    }

    fun clearMisses() {
        directory.walkTopDown().filter { it.isFile && it.name.endsWith(".miss") }.forEach { it.delete() }
    }

    fun download(rom: RomEntry): Result {
        val thumb = rom.info?.thumb ?: return Result.MISSING
        val target = fileFor(rom.system, thumb)
        if (target.isFile) {
            return Result.DOWNLOADED
        }
        val urls = rom.system.thumbnailSystems.flatMap { system ->
            listOf(
                "https://thumbnails.libretro.com/${Uri.encode(system)}/Named_Boxarts/${Uri.encode(thumb)}.png",
                "https://raw.githubusercontent.com/libretro-thumbnails/${Uri.encode(system.replace(' ', '_'))}/master/Named_Boxarts/${Uri.encode(thumb)}.png",
            )
        }
        for (address in urls) {
            val url = URL(address)
            val bytes = try {
                fetch(url)
            } catch (e: FileNotFoundException) {
                continue
            } catch (e: Exception) {
                return Result.FAILED
            } ?: continue
            return if (saveScaled(bytes, target)) Result.DOWNLOADED else Result.FAILED
        }
        missMarker(target).writeText("")
        return Result.MISSING
    }

    private fun fetch(url: URL): ByteArray? {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("User-Agent", "Omega")
        return try {
            when (connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.use { it.readBytes() }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw java.io.IOException("HTTP ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun saveScaled(bytes: ByteArray, target: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIZE) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        val scale = MAX_SIZE.toFloat() / maxOf(decoded.width, decoded.height)
        val bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        } else {
            decoded
        }
        val temp = File(target.parentFile, "${target.name}.tmp")
        @Suppress("DEPRECATION")
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        temp.outputStream().use { bitmap.compress(format, 85, it) }
        if (bitmap !== decoded) {
            bitmap.recycle()
        }
        decoded.recycle()
        return temp.renameTo(target)
    }

    private fun missMarker(target: File): File = File(target.parentFile, target.nameWithoutExtension + ".miss")

    enum class Result { DOWNLOADED, MISSING, FAILED }

    private companion object {
        const val MAX_SIZE = 384
        const val RETRY_AFTER_MS = 30L * 24 * 60 * 60 * 1000
    }
}
