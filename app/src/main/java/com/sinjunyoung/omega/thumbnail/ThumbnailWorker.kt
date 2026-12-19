package com.sinjunyoung.omega.thumbnail

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.home.BackgroundWork
import com.sinjunyoung.omega.library.LocalBoxart
import com.sinjunyoung.omega.library.RomMetadataStore

class ThumbnailWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val paths = AppPaths(applicationContext)
        val store = ThumbnailStore(paths.thumbnails)
        val pending = RomMetadataStore.get(paths).all().filter { !it.prefersIcon && !LocalBoxart.hasFolder(it) && store.needsDownload(it) }
        var failures = 0
        for (rom in pending) {
            if (isStopped || BackgroundWork.gameRunning) {
                return Result.retry()
            }
            if (store.download(rom) == ThumbnailStore.Result.FAILED && ++failures >= 10) {
                return Result.retry()
            }
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "omega-thumbnails"

        fun schedule(context: Context, allowMetered: Boolean) {
            if (BackgroundWork.gameRunning) {
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setRequiresStorageNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<ThumbnailWorker>().setConstraints(constraints).build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}
