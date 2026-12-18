package com.sinjunyoung.omega.library

import android.util.Log
import com.sinjunyoung.omega.core.GameSystem
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

object ScanLog {
    private const val TAG = "OmegaScan"
    private val failures = AtomicInteger()
    private val skipped = AtomicInteger()

    fun reset() {
        failures.set(0)
        skipped.set(0)
    }

    fun failed(step: String, file: File, error: Throwable) {
        failures.incrementAndGet()
        Log.w(TAG, "$step failed: ${file.path}", error)
    }

    fun unreadable(directory: File, reason: String) {
        failures.incrementAndGet()
        Log.w(TAG, "cannot read folder ${directory.path}: $reason")
    }

    fun skipped(file: File) {
        skipped.incrementAndGet()
        Log.i(TAG, "not recognized: ${file.path}")
    }

    /** Counted with the unrecognized files when the scan drops it; this line only says why. */
    fun unsupported(file: File, system: GameSystem) {
        Log.i(TAG, "no ${system.name} core opens .${file.extension}: ${file.path}")
    }

    fun summary(): String = "${failures.get()} errors, ${skipped.get()} not recognized"
}
