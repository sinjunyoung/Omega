package com.sinjunyoung.omega.core

import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.download.CoreDownloader
import kotlinx.coroutines.CancellationException

data class CoreDownloadProgress(val name: String, val index: Int, val total: Int, val progress: Float)

class CorePrefetcher(paths: AppPaths) {
    private val downloader = CoreDownloader(paths)

    fun missing(systems: Set<GameSystem>): List<CoreDescriptor> =
        systems.sortedBy { it.ordinal }
            .mapNotNull { CoreRegistry.defaultFor(it) }
            .filter { it.source is CoreSource.Libretro }
            .distinctBy { (it.source as CoreSource.Libretro).libraryName }
            .filter { !downloader.isInstalled(it.source as CoreSource.Libretro) }

    suspend fun prefetch(systems: Set<GameSystem>, onProgress: (CoreDownloadProgress) -> Unit) {
        val pending = missing(systems)
        for ((index, descriptor) in pending.withIndex()) {
            val source = descriptor.source as CoreSource.Libretro
            onProgress(CoreDownloadProgress(descriptor.displayName, index + 1, pending.size, 0f))
            try {
                downloader.ensure(source) { onProgress(CoreDownloadProgress(descriptor.displayName, index + 1, pending.size, it)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Prefetch failed for ${descriptor.id}: ${e.message}")
            }
        }
    }

    private companion object {
        const val TAG = "OmegaCores"
    }
}
