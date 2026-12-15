package com.sinjunyoung.omega.emulation

import com.sinjunyoung.omega.core.EmulatorCore
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

class EmulationSession(private val core: EmulatorCore) {
    @Volatile
    private var running = false

    @Volatile
    var paused = false

    @Volatile
    var speed: FastForwardSpeed = FastForwardSpeed.Normal

    @Volatile
    private var redrawRequested = false

    @Volatile
    private var unloadCore = false

    @Volatile
    var framesRun = 0L
        private set

    @Volatile
    var onAspectChanged: ((Float) -> Unit)? = null

    private var aspect = 0f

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

    suspend fun <T> call(task: () -> T): T = suspendCoroutine { continuation ->
        post { continuation.resume(task()) }
    }

    fun <T> callBlocking(timeoutMillis: Long, task: () -> T): T? {
        if (!running) {
            return null
        }
        val latch = CountDownLatch(1)
        var result: T? = null
        post {
            result = task()
            latch.countDown()
        }
        latch.await(timeoutMillis, TimeUnit.MILLISECONDS)
        return result
    }

    fun requestRedraw() {
        redrawRequested = true
    }

    fun stop(unloadCore: Boolean = false) {
        this.unloadCore = unloadCore
        running = false
        val current = thread
        if (current == null) {
            if (unloadCore) {
                core.unload()
            }
            return
        }
        current.join()
        thread = null
        drainTasks()
    }

    private fun loop(frameNanos: Long) {
        var appliedPaused = false
        var appliedSpeed = FastForwardSpeed.Normal
        var next = System.nanoTime()
        while (running) {
            drainTasks()

            val shouldPause = paused
            if (shouldPause != appliedPaused) {
                core.setPaused(shouldPause)
                appliedPaused = shouldPause
            }
            val currentSpeed = speed
            if (currentSpeed != appliedSpeed) {
                core.setFastForward(currentSpeed.multiplier)
                appliedSpeed = currentSpeed
            }
            if (shouldPause) {
                if (redrawRequested) {
                    redrawRequested = false
                    core.redraw()
                }
                Thread.sleep(16)
                next = System.nanoTime()
                continue
            }

            core.runFrame()
            framesRun++
            if (framesRun % ASPECT_CHECK_FRAMES == 1L) {
                checkAspect()
            }

            if (currentSpeed == FastForwardSpeed.Max) {
                next = System.nanoTime()
                continue
            }
            next += frameNanos / currentSpeed.multiplier
            val remaining = next - System.nanoTime()
            if (remaining > 0) {
                LockSupport.parkNanos(remaining)
            } else if (remaining < -frameNanos * MAX_LAG_FRAMES) {
                next = System.nanoTime()
            }
        }
        drainTasks()
        if (unloadCore) {
            core.unload()
        } else {
            core.releaseRenderer()
        }
    }

    private fun checkAspect() {
        val current = core.aspectRatio()
        if (current > 0f && kotlin.math.abs(current - aspect) > 0.001f) {
            aspect = current
            onAspectChanged?.invoke(current)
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
        private const val ASPECT_CHECK_FRAMES = 30L
    }
}
