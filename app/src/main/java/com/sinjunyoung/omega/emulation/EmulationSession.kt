package com.sinjunyoung.omega.emulation

import com.sinjunyoung.omega.core.EmulatorCore
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import android.util.Log
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.coroutines.resumeWithException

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

    // Set once the last tasks have run after stop: a task posted later would never run, and a
    // call waiting on it would wait for good
    private val closeLock = Any()
    private var closed = false

    fun start() {
        if (running) {
            return
        }
        running = true
        thread = Thread({ loop() }, "OmegaEmulation").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    /** Queues [task] for the emulation thread; false, and not queued, once the session has stopped. */
    fun post(task: () -> Unit): Boolean = synchronized(closeLock) {
        if (closed) {
            false
        } else {
            tasks.add(task)
            true
        }
    }

    /** Runs [task] on the emulation thread; what it throws is thrown here, and so is a stop before it ran. */
    suspend fun <T> call(task: () -> T): T = suspendCancellableCoroutine { continuation ->
        if (!post { continuation.resumeWith(runCatching(task)) }) {
            continuation.resumeWithException(IllegalStateException("Emulation stopped"))
        }
    }

    fun <T> callBlocking(timeoutMillis: Long, task: () -> T): T? {
        if (!running) {
            return null
        }
        val latch = CountDownLatch(1)
        val abandoned = AtomicBoolean(false)
        val result = AtomicReference<T?>(null)
        val posted = post {
            // Given up on by the caller before its turn came: not run at all. Left in the queue,
            // a timed-out auto save still ran when the loop drained its tasks on stop, so the
            // exit paid for a whole save state it then threw away
            try {
                if (!abandoned.get()) {
                    result.set(task())
                }
            } finally {
                latch.countDown()
            }
        }
        if (!posted) {
            return null
        }
        if (!latch.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
            abandoned.set(true)
        }
        return result.get()
    }

    fun requestRedraw() {
        redrawRequested = true
    }

    fun stop(unloadCore: Boolean = false) {
        this.unloadCore = unloadCore
        running = false
        val current = thread
        if (current == null) {
            close()
            if (unloadCore) {
                core.unload()
            }
            return
        }
        current.join()
        thread = null
        close()
    }

    private fun close() {
        synchronized(closeLock) {
            closed = true
        }
        drainTasks()
    }

    private fun loop() {
        try {
            runLoop()
        } catch (e: Exception) {
            // The game stops where it is (the screen keeps its last frame) instead of the
            // exception ending the app; the core is still closed below
            Log.e(TAG, "Emulation loop failed", e)
            running = false
        } finally {
            drainTasks()
            try {
                if (unloadCore) {
                    core.unload()
                } else {
                    core.releaseRenderer()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Closing the core failed", e)
            }
        }
    }

    private fun runLoop() {
        var frameRate = core.videoInfo?.frameRate ?: 60.0
        var frameNanos = nanosPerFrame(frameRate)
        var appliedPaused = false
        var appliedSpeed = FastForwardSpeed.Normal
        var next = System.nanoTime()
        var windowStart = next
        var windowFrames = 0
        var windowAudio = -1.0
        var audioTempo = 1.0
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
                audioTempo = currentSpeed.multiplier.toDouble()
                windowStart = System.nanoTime()
                windowFrames = 0
                windowAudio = core.audioSeconds()
            }
            if (shouldPause) {
                if (redrawRequested) {
                    redrawRequested = false
                    core.redraw()
                }
                Thread.sleep(16)
                next = System.nanoTime()
                windowStart = next
                windowFrames = 0
                windowAudio = core.audioSeconds()
                continue
            }

            core.runFrame()
            framesRun++
            if (framesRun % ASPECT_CHECK_FRAMES == 1L) {
                checkAspect()
                // A game can change its frame rate after the load (SET_SYSTEM_AV_INFO, a 50 Hz mode):
                // paced at the old one it ran too fast or slow, and its sound with it
                val rate = core.frameRate()
                if (rate > 1.0 && rate != frameRate) {
                    Log.i(TAG, "frame rate $frameRate -> $rate")
                    frameRate = rate
                    frameNanos = nanosPerFrame(rate)
                }
            }

            if (currentSpeed == FastForwardSpeed.Max) {
                next = System.nanoTime()
                continue
            }
            windowFrames++
            val now = System.nanoTime()
            val elapsed = now - windowStart
            if (elapsed >= TEMPO_WINDOW_NANOS) {
                val audio = core.audioSeconds()
                val audioSpeed = if (windowAudio >= 0.0 && audio > windowAudio) (audio - windowAudio) * NANOS_PER_SECOND / elapsed else 0.0
                if (currentSpeed != FastForwardSpeed.Normal) {
                    val frameSpeed = windowFrames.toDouble() * frameNanos / elapsed
                    val measured = (if (audioSpeed > 0.0) audioSpeed else frameSpeed).coerceIn(1.0, currentSpeed.multiplier.toDouble())
                    val tempo = audioTempo + (measured - audioTempo) * TEMPO_SMOOTHING
                    if (kotlin.math.abs(tempo - audioTempo) >= audioTempo * TEMPO_THRESHOLD) {
                        audioTempo = tempo
                        core.setAudioTempo(tempo)
                    }
                } else if (audioSpeed > 0.0) {
                    val measured = if (audioSpeed >= SLOW_RECOVERED) 1.0 else audioSpeed.coerceAtLeast(SLOW_MIN_TEMPO)
                    val tempo = if (measured == 1.0) 1.0 else audioTempo + (measured - audioTempo) * TEMPO_SMOOTHING
                    if (tempo != audioTempo && (tempo == 1.0 || kotlin.math.abs(tempo - audioTempo) >= audioTempo * TEMPO_THRESHOLD)) {
                        audioTempo = tempo
                        core.setAudioTempo(tempo)
                    }
                }
                windowStart = now
                windowFrames = 0
                windowAudio = audio
            }
            next += frameNanos / currentSpeed.multiplier
            val remaining = next - System.nanoTime()
            if (remaining > 0) {
                LockSupport.parkNanos(remaining)
            } else if (remaining < -frameNanos * MAX_LAG_FRAMES) {
                next = System.nanoTime()
            }
        }
    }

    private fun nanosPerFrame(rate: Double): Long = (NANOS_PER_SECOND / rate).toLong()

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
            // One failing task (a setting a core rejects) must not take the emulation thread down
            try {
                task()
            } catch (e: Exception) {
                Log.e(TAG, "Emulation task failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "OmegaEmulation"
        private const val MAX_LAG_FRAMES = 5
        private const val TEMPO_WINDOW_NANOS = 300_000_000L
        private const val TEMPO_SMOOTHING = 0.6
        private const val TEMPO_THRESHOLD = 0.02
        private const val SLOW_RECOVERED = 0.97
        private const val SLOW_MIN_TEMPO = 0.5
        private const val NANOS_PER_SECOND = 1_000_000_000.0
        private const val ASPECT_CHECK_FRAMES = 30L
    }
}
