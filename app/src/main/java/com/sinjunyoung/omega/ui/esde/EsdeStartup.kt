package com.sinjunyoung.omega.ui.esde

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Start-up timings of the ES-DE home in the log (/Omega/logs): time since the app process started at each step, each step
 * logged once, so a slow start shows where the time goes.
 */
object EsdeStartup {
    private const val TAG = "OmegaStartup"
    private val logged = HashSet<String>()

    fun mark(step: String) {
        synchronized(logged) {
            if (!logged.add(step)) {
                return
            }
        }
        Log.i(TAG, "${SystemClock.uptimeMillis() - Process.getStartUptimeMillis()} ms: $step")
    }

    /** Runs [block] and logs how long it took, every time. */
    inline fun <T> timed(step: String, block: () -> T): T {
        val start = SystemClock.uptimeMillis()
        val result = block()
        Log.i("OmegaStartup", "$step took ${SystemClock.uptimeMillis() - start} ms")
        return result
    }
}
