package com.sinjunyoung.omega.emulation

import com.sinjunyoung.omega.core.EmulatorCore
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.locks.LockSupport

class EmulationSession(private val core: EmulatorCore) {
    @Volatile
    private var running = false

    @Volatile
    var paused = false

    private val tasks = ConcurrentLinkedQueue<() -> Unit>()
    private var thread: Thread? = null

    fun start() {
        if (running) {
            return
        }
        running = true
        val frameNanos = (1_000_000_000.0 / (core.videoInfo?.frameRate ?: 60.0)).toLong()
        thread = Thread({ loop(frameNanos) }, "OmegaEmulation").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun post(task: () -> Unit) {
        tasks.add(task)
    }

    fun stop() {
        running = false
        thread?.join()
        thread = null
        drainTasks()
    }

    private fun loop(frameNanos: Long) {
        var appliedPaused = false
        var next = System.nanoTime()
        while (running) {
            drainTasks()

            val shouldPause = paused
            if (shouldPause != appliedPaused) {
                core.setPaused(shouldPause)
                appliedPaused = shouldPause
            }
            if (shouldPause) {
                Thread.sleep(16)
                next = System.nanoTime()
                continue
            }

            core.runFrame()

            next += frameNanos
            val remaining = next - System.nanoTime()
            if (remaining > 0) {
                LockSupport.parkNanos(remaining)
            } else if (remaining < -frameNanos * MAX_LAG_FRAMES) {
                next = System.nanoTime()
            }
        }
    }

    private fun drainTasks() {
        while (true) {
            val task = tasks.poll() ?: break
            task()
        }
    }

    companion object {
        private const val MAX_LAG_FRAMES = 5
    }
}
