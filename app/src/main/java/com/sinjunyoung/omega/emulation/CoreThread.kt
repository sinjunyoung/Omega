package com.sinjunyoung.omega.emulation

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * The one thread every core runs on, for the life of the process: a game is loaded, run frame by frame and unloaded
 * here, and so is everything else that calls into a core (save states, discs, settings, the auto save). Before, a game
 * was loaded on one thread and run on another made for it, and closed on the first again.
 *
 * Work for the thread is a queue, run in order: the next game's load waits behind the closing of the one before it, and
 * [idle] tells when that is done. While a game runs ([EmulationSession]) the thread runs its frames and the queued work
 * between them; with no game it only waits for work.
 *
 * What a core is called with from other threads is in LibretroNative: input, surfaces and the screen layout only.
 */
object CoreThread {
    private const val TAG = "OmegaCoreThread"

    private val queue = LinkedBlockingQueue<() -> Unit>()

    /** The game being run; read and written on the thread only. */
    private var session: EmulationSession? = null

    private val thread = Thread(::loop, "OmegaCore").apply {
        priority = Thread.MAX_PRIORITY
        isDaemon = true
        start()
    }

    val isCurrent: Boolean get() = Thread.currentThread() === thread

    /** Queues [task]; a task that throws is logged and the thread goes on. */
    fun post(task: () -> Unit) {
        queue.add(task)
    }

    /** Runs [task] on the thread (at once when called there) and returns what it gives; what it throws is thrown here. */
    suspend fun <T> call(task: () -> T): T {
        if (isCurrent) {
            return task()
        }
        return suspendCancellableCoroutine { continuation ->
            post { continuation.resumeWith(runCatching(task)) }
        }
    }

    /**
     * True once everything queued before (a game being closed) has run, false if it is still running after
     * [timeoutMillis]: a core that never finishes closing must not leave the next game waiting for good.
     */
    suspend fun idle(timeoutMillis: Long): Boolean = withContext(Dispatchers.IO) {
        val done = CountDownLatch(1)
        post { done.countDown() }
        done.await(timeoutMillis, TimeUnit.MILLISECONDS)
    }

    /** Starts running [game]'s frames; on the thread. */
    internal fun begin(game: EmulationSession) {
        check(isCurrent)
        session?.let { Log.w(TAG, "a game began while another was running; the other stops") }
        session = game
    }

    /** Stops running [game]'s frames; on the thread. */
    internal fun end(game: EmulationSession) {
        check(isCurrent)
        if (session === game) {
            session = null
        }
    }

    /** Runs the work queued so far; called by the running game between frames. */
    internal fun runQueued() {
        while (true) {
            val task = queue.poll() ?: return
            run(task)
        }
    }

    /** Waits up to [nanos] for work and runs it, so a game waiting for its next frame still answers at once. */
    internal fun runQueued(nanos: Long) {
        if (nanos <= 0L) {
            runQueued()
            return
        }
        val task = queue.poll(nanos, TimeUnit.NANOSECONDS) ?: return
        run(task)
        runQueued()
    }

    private fun loop() {
        while (true) {
            val game = session
            if (game == null) {
                run(queue.take())
                continue
            }
            try {
                game.step()
            } catch (e: Exception) {
                // The game stops where it is (the screen keeps its last frame) instead of the exception ending the
                // app; it is closed when its screen closes it
                Log.e(TAG, "Emulation failed", e)
                game.failed(e)
            }
        }
    }

    private fun run(task: () -> Unit) {
        try {
            task()
        } catch (e: Exception) {
            Log.e(TAG, "Core task failed", e)
        }
    }
}
