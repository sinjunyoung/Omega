package com.sinjunyoung.omega.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.sinjunyoung.omega.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class AppRelease(val version: String, val apkUrl: String, val size: Long)

class AppUpdater(private val context: Context) {
    val enabled: Boolean get() = BuildConfig.APP_UPDATES

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    fun latest(): AppRelease? {
        val releases = JSONArray(Http.getText(RELEASES_URL))
        return (0 until releases.length()).map { releases.getJSONObject(it) }
            .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
            .mapNotNull { release ->
                val version = parse(release.optString("tag_name")) ?: return@mapNotNull null
                val assets = release.optJSONArray("assets") ?: return@mapNotNull null
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@mapNotNull null
                version to AppRelease(version.joinToString("."), apk.optString("browser_download_url"), apk.optLong("size"))
            }
            .maxWithOrNull { a, b -> compare(a.first, b.first) }
            ?.second
    }

    fun isNewer(release: AppRelease): Boolean {
        val current = parse(currentVersion.substringBefore('-')) ?: return true
        val remote = parse(release.version) ?: return false
        return compare(remote, current) > 0
    }

    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(directory, "omega-${release.version}.apk")
        if (target.isFile && (release.size <= 0 || target.length() == release.size)) {
            return@withContext target
        }
        directory.listFiles()?.forEach { it.delete() }
        val part = File(directory, "${target.name}.part")
        Http.download(release.apkUrl, part, onProgress)
        if (!part.renameTo(target)) {
            part.delete()
            throw java.io.IOException("Cannot save ${target.name}")
        }
        target
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    fun permissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

    suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("omega.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pending = PendingIntent.getBroadcast(context, sessionId, Intent(context, AppInstallReceiver::class.java), flags)
            session.commit(pending.intentSender)
        }
    }

    private fun parse(tag: String): List<Int>? =
        Regex("""^v?(\d+)\.(\d+)\.(\d+)$""").matchEntire(tag.trim())?.groupValues?.drop(1)?.map { it.toInt() }

    private fun compare(a: List<Int>, b: List<Int>): Int =
        a.zip(b).firstOrNull { it.first != it.second }?.let { it.first.compareTo(it.second) } ?: 0

    private companion object {
        const val RELEASES_URL = "https://api.github.com/repos/sinjunyoung/Omega/releases?per_page=30"
    }
}
