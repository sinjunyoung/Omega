package com.sinjunyoung.omega.emulation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

object CoreLifecycle {
    private val executor = Executors.newSingleThreadExecutor { task -> Thread(task, "OmegaCoreLifecycle") }

    fun run(task: () -> Unit) {
        executor.execute(task)
    }

    suspend fun idle() {
        withContext(Dispatchers.IO) { executor.submit {}.get() }
    }
}
