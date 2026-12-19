package com.sinjunyoung.omega.emulation

import android.util.Log
import com.sinjunyoung.omega.core.EmulatorCore
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resumeWithException

/**
 * A loaded game being run: [CoreThread] runs its frames ([step]), paced to the core's frame rate, with the work queued
 * for the core between them. [post] and [call] queue work for the core from any thread; after [stop] they fail at once.
 */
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
    var framesRun = 0L
        private set

    @Volatile
    var onAspectChanged: ((Float) -> Unit)? = null

    // Set at stop: work queued later would run on a closed core, and a call waiting on it would get nothing
    private val closeLock = Any()
    private var closed = false

    // The pacing state, on the core thread only
    private var stepping = false
    private var finished = false
    private var aspect = 0f
    private var frameRate = 60.0
    private var frameNanos = nanosPerFrame(frameRate)
    private var appliedPaused = false
    private var appliedSpeed = FastForwardSpeed.Normal
    private var next = 0L
    private var windowStart = 0L
    private var windowFrames = 0
    private var windowAudio = -1.0
    private var audioTempo = 1.0

    fun start() {
        if (running) {
            return
        }
        running = true
        CoreThread.post {
            if (finished) {
                return@post
            }
            frameRate = core.videoInfo?.frameRate ?: 60.0
            frameNanos = nanosPerFrame(frameRate)
            next = System.nanoTime()
            resetWindow(next)
            stepping = true
            CoreThread.begin(this)
        }
    }

    /** Queues [task] for the core thread; false, and not queued, once the session has stopped. */
    fun post(task: () -> Unit): Boolean = synchronized(closeLock) {
        if (closed) {
            false
        } else {
            CoreThread.post(task)
            true
        }
    }

    /** Runs [task] on the core thread; what it throws is thrown here, and so is a stop before it was queued. */
    suspend fun <T> call(task: () -> T): T {
        if (CoreThread.isCurrent) {
            check(!finished) { "Emulation stopped" }
            return task()
        }
        return suspendCancellableCoroutine { continuation ->
            if (!post { continuation.resumeWith(runCatching(task)) }) {
                continuation.resumeWithException(IllegalStateException("Emulation stopped"))
            }
        }
    }

    fun <T> callBlocking(timeoutMillis: Long, task: () -> T): T? {
        if (!running) {
            return null
        }
        if (CoreThread.isCurrent) {
            return task()
        }
        val latch = CountDownLatch(1)
        val abandoned = AtomicBoolean(false)
        val result = AtomicReference<T?>(null)
        val posted = post {
            // Given up on by the caller before its turn came: not run at all. Left in the queue,
            // a timed-out auto save still ran later, and the exit paid for a whole save state it then threw away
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

    /**
     * Stops the game: work queued before still runs, then its frames stop and the core is unloaded ([unloadCore]) or its
     * renderer released. From any thread; it does not wait (on the core thread it is done at once).
     */
    fun stop(unloadCore: Boolean = false) {
        synchronized(closeLock) {
            closed = true
        }
        running = false
        if (CoreThread.isCurrent) {
            finish(unloadCore)
        } else {
            CoreThread.post { finish(unloadCore) }
        }
    }

    private fun finish(unloadCore: Boolean) {
        if (finished) {
            return
        }
        finished = true
        stepping = false
        CoreThread.end(this)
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

    /** A step threw: the frames stop where they are (the screen keeps its last frame); [stop] still closes the core. */
    internal fun failed() {
        stepping = false
        running = false
        CoreThread.end(this)
        try {
            core.releaseRenderer()
        } catch (e: Exception) {
            Log.e(TAG, "Releasing the renderer failed", e)
        }
    }

    /** One frame, or one wait while paused, with the queued work run before and while waiting; on the core thread. */
    internal fun step() {
        CoreThread.runQueued()
        if (!stepping) {
            return
        }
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
            resetWindow(System.nanoTime())
        }
        if (shouldPause) {
            if (redrawRequested) {
                redrawRequested = false
                core.redraw()
            }
            CoreThread.runQueued(PAUSED_WAIT_NANOS)
            next = System.nanoTime()
            resetWindow(next)
            return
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
            return
        }
        windowFrames++
        val now = System.nanoTime()
        val elapsed = now - windowStart
        if (elapsed >= TEMPO_WINDOW_NANOS) {
            measureTempo(currentSpeed, now, elapsed)
        }
        next += frameNanos / currentSpeed.multiplier
        // Until the next frame is due, the queued work runs as it comes (a save state asked for, a setting)
        while (stepping) {
            val remaining = next - System.nanoTime()
            if (remaining <= 0) {
                if (remaining < -frameNanos * MAX_LAG_FRAMES) {
                    next = System.nanoTime()
                }
                break
            }
            CoreThread.runQueued(remaining)
        }
    }

    private fun measureTempo(currentSpeed: FastForwardSpeed, now: Long, elapsed: Long) {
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

    private fun resetWindow(now: Long) {
        windowStart = now
        windowFrames = 0
        windowAudio = core.audioSeconds()
    }

    private fun nanosPerFrame(rate: Double): Long = (NANOS_PER_SECOND / rate).toLong()

    private fun checkAspect() {
        val current = core.aspectRatio()
        if (current > 0f && kotlin.math.abs(current - aspect) > 0.001f) {
            aspect = current
            onAspectChanged?.invoke(current)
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
        private const val PAUSED_WAIT_NANOS = 16_000_000L
    }
}
