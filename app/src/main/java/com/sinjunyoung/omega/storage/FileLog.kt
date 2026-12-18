package com.sinjunyoung.omega.storage

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileLog {
    private const val TAG = "OmegaLog"
    private const val FOLDER = "logs"
    private const val SUFFIX = ".log.txt"
    private const val KEEP = 10

    private var process: java.lang.Process? = null
    private var directory: File? = null

    @Synchronized
    fun start(context: Context) {
        val target = File(UserStorage.root(context), FOLDER)
        if (process != null && target == directory) {
            return
        }
        stop()
        if (!target.isDirectory && !target.mkdirs()) {
            Log.w(TAG, "cannot create ${target.path}")
            return
        }
        prune(target)
        val now = Date()
        val name = SimpleDateFormat("yyMMdd_HHmmss", Locale.US).format(now) + SUFFIX
        val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(now)
        val file = File(target, name)
        try {
            process = ProcessBuilder(
                "logcat", "-v", "time", "-b", "main,system,crash", "--uid=${Process.myUid()}", "-T", since, "-f", file.path,
            )
                .redirectErrorStream(true)
                .start()
            directory = target
            Log.i(TAG, "writing log to ${file.path}")
        } catch (e: Exception) {
            Log.w(TAG, "cannot start logcat", e)
        }
    }

    @Synchronized
    private fun stop() {
        process?.destroy()
        process = null
        directory = null
    }

    private fun prune(target: File) {
        target.listFiles { file -> file.isFile && file.name.endsWith(SUFFIX) }
            ?.sortedByDescending { it.name }
            ?.drop(KEEP - 1)
            ?.forEach { it.delete() }
    }
}
