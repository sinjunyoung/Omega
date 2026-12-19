package com.sinjunyoung.omega.storage

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FileLog {
    private const val TAG = "OmegaLog"
    private const val FOLDER = "logs"
    private const val SUFFIX = ".log.txt"
    private const val KEEP = 10
    private const val TIME_LENGTH = 19
    private const val REPEAT_LIMIT = 5
    private const val MAX_KEYS = 20_000
    private const val SOFT_LIMIT = 8L * 1024 * 1024
    private const val HARD_LIMIT = 16L * 1024 * 1024
    private const val PREFS = "omega_log"
    private const val KEY_LAST_EXIT = "last_exit_timestamp"
    private const val MAX_EXITS = 5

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
            val started = ProcessBuilder(
                "logcat", "-v", "time", "-b", "main,system,crash", "--uid=${Process.myUid()}", "-T", since,
            )
                .redirectErrorStream(true)
                .start()
            process = started
            directory = target
            Thread({ copy(started, file) }, TAG).apply { isDaemon = true }.start()
            Log.i(TAG, "writing log to ${file.path}")
        } catch (e: Exception) {
            Log.w(TAG, "cannot start logcat", e)
        }
        logLastExit(context, if (directory == target) file else null)
    }

    // Kills by the system (low memory, SIGKILL) and native crashes leave nothing in this app's own log: the logcat
    // reader dies with the process. Android keeps why each process ended, so the next start writes every exit since
    // the last one it wrote (newest first in the list, written oldest first), with the process it was. A native crash
    // also leaves its tombstone, saved next to the log as <log name>.tombstone<n>.pb (protobuf, decoded off the device).
    private fun logLastExit(context: Context, logFile: File?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return
        }
        try {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val last = prefs.getLong(KEY_LAST_EXIT, 0L)
            val exits = manager.getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
                .filter { it.timestamp > last }
                .sortedBy { it.timestamp }
            if (exits.isEmpty()) {
                return
            }
            prefs.edit().putLong(KEY_LAST_EXIT, exits.last().timestamp).apply()
            val format = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
            exits.forEachIndexed { index, exit ->
                Log.w(
                    TAG,
                    "previous exit at ${format.format(Date(exit.timestamp))}: reason=${exitReason(exit.reason)} " +
                        "status=${exit.status} process=${exit.processName} pid=${exit.pid} " +
                        "importance=${exit.importance} pss=${exit.pss}KB rss=${exit.rss}KB " +
                        "description=${exit.description}",
                )
                if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && logFile != null) {
                    saveTrace(exit, File(logFile.parentFile, logFile.name.removeSuffix(SUFFIX) + ".tombstone$index.pb"))
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "cannot read previous exit", e)
        }
    }

    private fun saveTrace(exit: ApplicationExitInfo, target: File) {
        try {
            val input = exit.traceInputStream ?: run {
                Log.w(TAG, "no tombstone for pid ${exit.pid}")
                return
            }
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            Log.w(TAG, "tombstone of pid ${exit.pid} saved to ${target.path} (${target.length()} bytes)")
        } catch (e: Exception) {
            Log.w(TAG, "cannot save tombstone: ${e.message}")
        }
    }

    private fun exitReason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "UNKNOWN($reason)"
    }

    @Synchronized
    private fun stop() {
        process?.destroy()
        process = null
        directory = null
    }

    private fun copy(source: java.lang.Process, file: File) {
        try {
            source.inputStream.bufferedReader().use { reader ->
                file.bufferedWriter().use { writer ->
                    val filter = LineFilter(writer)
                    while (true) {
                        val line = reader.readLine() ?: break
                        filter.write(line)
                        if (!reader.ready()) {
                            writer.flush()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "log copy stopped: ${e.message}")
        }
    }

    private class LineFilter(private val writer: Writer) {
        private val counts = HashMap<String, Int>()
        private var written = 0L
        private var softNoted = false
        private var hardNoted = false

        fun write(line: String) {
            if (written >= HARD_LIMIT) {
                if (!hardNoted) {
                    hardNoted = true
                    emit("--------- log size limit reached, nothing more is written")
                }
                return
            }
            if (written >= SOFT_LIMIT && !important(line)) {
                if (!softNoted) {
                    softNoted = true
                    emit("--------- log size over ${SOFT_LIMIT / (1024 * 1024)} MB, only warnings and errors from here")
                }
                return
            }
            if (line.length <= TIME_LENGTH) {
                emit(line)
                return
            }
            if (counts.size >= MAX_KEYS) {
                counts.clear()
            }
            val key = line.substring(TIME_LENGTH)
            val count = (counts[key] ?: 0) + 1
            counts[key] = count
            when {
                count <= REPEAT_LIMIT -> emit(line)
                count == REPEAT_LIMIT + 1 -> emit("${line.substring(0, TIME_LENGTH)}(same line repeated $REPEAT_LIMIT times, further repeats omitted) $key")
            }
        }

        private fun important(line: String): Boolean =
            line.length > TIME_LENGTH && line[TIME_LENGTH] in "WEF"

        private fun emit(line: String) {
            writer.write(line)
            writer.write("\n")
            written += line.length + 1
        }
    }

    private fun prune(target: File) {
        target.listFiles { file -> file.isFile && file.name.endsWith(SUFFIX) }
            ?.sortedByDescending { it.name }
            ?.drop(KEEP - 1)
            ?.forEach { it.delete() }
        // A tombstone goes with its log
        val logs = target.list()?.filter { it.endsWith(SUFFIX) }?.map { it.removeSuffix(SUFFIX) }?.toSet().orEmpty()
        target.listFiles { file -> file.isFile && file.name.endsWith(".pb") }
            ?.filter { it.name.substringBefore(".tombstone") !in logs }
            ?.forEach { it.delete() }
    }
}
