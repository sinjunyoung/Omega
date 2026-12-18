package com.sinjunyoung.omega.emulation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable
import java.util.concurrent.Executors

object CoreLifecycle {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "OmegaCoreLifecycle") }

    fun run(task: () -> Unit) {
        executor.execute(task)
    }

    suspend fun <T> call(task: () -> T): T = withContext(Dispatchers.IO) { executor.submit(Callable(task)).get() }

    suspend fun idle() {
        withContext(Dispatchers.IO) { executor.submit {}.get() }
    }
}
