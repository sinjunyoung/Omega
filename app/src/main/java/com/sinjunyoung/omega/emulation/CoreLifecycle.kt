package com.sinjunyoung.omega.emulation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object CoreLifecycle {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "OmegaCoreLifecycle") }

    fun run(task: () -> Unit) {
        executor.execute(task)
    }

    suspend fun <T> call(task: () -> T): T = withContext(Dispatchers.IO) { executor.submit(Callable(task)).get() }

    // True once everything queued before (a game being closed) has finished, false if it is still
    // running after timeoutMillis. The wait gives up at the timeout: a core that never finishes
    // closing must not leave the next game waiting for good.
    suspend fun idle(timeoutMillis: Long): Boolean = withContext(Dispatchers.IO) {
        val marker = executor.submit {}
        try {
            marker.get(timeoutMillis, TimeUnit.MILLISECONDS)
            true
        } catch (e: TimeoutException) {
            false
        }
    }
}
