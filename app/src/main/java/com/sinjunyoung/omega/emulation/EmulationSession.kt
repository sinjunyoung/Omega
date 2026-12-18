package com.sinjunyoung.omega.emulation

import com.sinjunyoung.omega.core.EmulatorCore
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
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
        val abandoned = AtomicBoolean(false)
        var result: T? = null
        post {
            // Given up on by the caller before its turn came: not run at all. Left in the queue,
            // a timed-out auto save still ran when the loop drained its tasks on stop, so the
            // exit paid for a whole save state it then threw away
            if (!abandoned.get()) {
                result = task()
            }
            latch.countDown()
        }
        if (!latch.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
            abandoned.set(true)
        }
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
        private const val TEMPO_WINDOW_NANOS = 300_000_000L
        private const val TEMPO_SMOOTHING = 0.6
        private const val TEMPO_THRESHOLD = 0.02
        private const val SLOW_RECOVERED = 0.97
        private const val SLOW_MIN_TEMPO = 0.5
        private const val NANOS_PER_SECOND = 1_000_000_000.0
        private const val ASPECT_CHECK_FRAMES = 30L
    }
}
