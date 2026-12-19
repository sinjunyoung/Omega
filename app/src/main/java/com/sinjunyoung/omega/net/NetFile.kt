package com.sinjunyoung.omega.net

import android.util.Log
import com.sinjunyoung.omega.probe.ByteSource
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * A file on a share, read through a block cache.
 *
 * Emulators read in small pieces (a 2 KiB disc sector, a 64 KiB chunk of a compressed image), and
 * over Wi-Fi each SMB request costs a round trip of a few ms. So reads are served from 128 KiB blocks:
 * the first read of a block fetches all of it, and reading blocks in order fetches up to 1 MiB ahead
 * in the background, so a game streaming a disc rarely waits for the network while a probe reading
 * a header fetches only the blocks it touches.
 */
class NetFile internal constructor(private val share: NetShare, val relative: String, private val urgent: Boolean = false) : Closeable {
    @Volatile
    private var handle: Smb.Handle = Smb.openHandle(share, relative, urgent)

    val length: Long = handle.length

    private val lock = Any()

    private val blocks = object : LinkedHashMap<Long, ByteArray>(MAX_BLOCKS, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>): Boolean = size > MAX_BLOCKS
    }

    private val pending = HashMap<Long, Future<ByteArray>>()

    private var lastBlock = -2L

    /** Blocks read one after another so far. */
    private var run = 0

    @Volatile
    private var closed = false

    /** Bumped at each reopen: a reader that failed on a handle already replaced uses the new one, not opens a third. */
    private var generation = 0

    private val reopening = Any()

    /** Reads up to [size] bytes at [position] into [buffer]; -1 at the end of the file. */
    fun read(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size <= 0) {
            return 0
        }
        if (position >= length) {
            return -1
        }
        val end = minOf(length, position + size)
        var done = 0
        var at = position
        while (at < end) {
            val index = at / BLOCK
            val block = block(index)
            val inBlock = (at - index * BLOCK).toInt()
            val count = minOf(block.size - inBlock, (end - at).toInt())
            if (count <= 0) {
                break
            }
            System.arraycopy(block, inBlock, buffer, offset + done, count)
            done += count
            at += count
        }
        return done
    }

    fun read(position: Long, size: Int): ByteArray {
        val buffer = ByteArray(maxOf(0, minOf(size.toLong(), length - position).toInt()))
        var done = 0
        while (done < buffer.size) {
            val read = read(position + done, buffer, done, buffer.size - done)
            if (read <= 0) {
                break
            }
            done += read
        }
        return if (done == buffer.size) buffer else buffer.copyOf(done)
    }

    private fun block(index: Long): ByteArray {
        val waiting: Future<ByteArray>?
        synchronized(lock) {
            // Read-ahead follows how the file is read: none for the scattered reads of a probe (a disc
            // header, a CHD map), one block more for each further block read in order, up to MAX_AHEAD.
            if (index != lastBlock) {
                run = if (index == lastBlock + 1) run + 1 else 0
                lastBlock = index
                if (run > 0) {
                    readAhead(index, minOf(run.toLong(), MAX_AHEAD))
                }
            }
            blocks[index]?.let { return it }
            waiting = pending[index]
        }
        val data = if (waiting != null) {
            try {
                waiting.get(WAIT_S, java.util.concurrent.TimeUnit.SECONDS)
            } catch (e: ExecutionException) {
                fetch(index)
            } catch (e: java.util.concurrent.TimeoutException) {
                fetch(index)
            } catch (e: java.util.concurrent.CancellationException) {
                // The read-ahead was cancelled (the file closing): read it here, which says why it cannot
                fetch(index)
            }
        } else {
            fetch(index)
        }
        synchronized(lock) {
            blocks[index] = data
        }
        return data
    }

    private fun readAhead(index: Long, count: Long) {
        val lastIndex = (length - 1) / BLOCK
        for (next in index + 1..minOf(index + count, lastIndex)) {
            if (next in blocks || next in pending) {
                continue
            }
            pending[next] = prefetcher.submit<ByteArray> {
                try {
                    fetch(next).also { data ->
                        synchronized(lock) {
                            if (!closed) {
                                blocks[next] = data
                            }
                        }
                    }
                } finally {
                    synchronized(lock) { pending.remove(next) }
                }
            }
        }
    }

    private fun fetch(index: Long): ByteArray {
        val start = index * BLOCK
        val size = minOf(BLOCK.toLong(), length - start).toInt()
        val data = ByteArray(size)
        var attempt = 0
        while (true) {
            val (current, seen) = synchronized(lock) { handle to generation }
            try {
                var done = 0
                while (done < size) {
                    val read = current.file.read(data, start + done, done, size - done)
                    if (read <= 0) {
                        throw IOException("${share.label}/$relative: end of file at ${start + done} of $length")
                    }
                    done += read
                }
                return data
            } catch (e: Exception) {
                if (closed || attempt++ > 0) {
                    throw if (e is IOException) e else IOException(e)
                }
                // The session dropped (server restart, Wi-Fi woke up): open the file again once.
                Log.w(TAG, "${share.label}/$relative: reopening after ${e.javaClass.simpleName}: ${e.message}")
                reopen(seen)
            }
        }
    }

    /**
     * Opens the file again after the handle of [failedGeneration] failed. The reader and the read-ahead threads can fail
     * together: one reopens, the others wait for it and use its handle — each reopening, they closed the handle another had
     * just opened and that read failed too. The new handle is opened outside [lock] (it is network I/O): readers of cached
     * blocks go on meanwhile. A file closed meanwhile closes the new handle at once.
     */
    private fun reopen(failedGeneration: Int) {
        synchronized(reopening) {
            if (synchronized(lock) { generation } != failedGeneration || closed) {
                return
            }
            val fresh = Smb.openHandle(share, relative, urgent)
            val old = synchronized(lock) {
                if (closed) {
                    null
                } else {
                    generation++
                    handle.also { handle = fresh }
                }
            }
            if (old == null) {
                runCatching { fresh.file.close() }
            } else {
                runCatching { old.file.close() }
            }
        }
    }

    override fun close() {
        val open = synchronized(lock) {
            closed = true
            pending.values.forEach { it.cancel(false) }
            pending.clear()
            blocks.clear()
            handle
        }
        runCatching { open.file.close() }
    }

    /** This file as a [ByteSource] for the ROM probes. */
    fun source(): ByteSource = object : ByteSource {
        override val length: Long get() = this@NetFile.length

        override fun read(offset: Long, size: Int): ByteArray = this@NetFile.read(offset, size)

        override fun close() = this@NetFile.close()
    }

    private companion object {
        const val TAG = "OmegaSmb"
        // Small enough that a probe reading a few sectors here and there fetches little (a server on
        // SMB 2.0.2 sends at most 64 KiB a request); streaming reads ramp up the read-ahead instead.
        const val BLOCK = 128 * 1024
        const val MAX_BLOCKS = 128
        const val MAX_AHEAD = 8L
        const val WAIT_S = 30L

        val prefetcher = Executors.newFixedThreadPool(4) { runnable ->
            Thread(runnable, "OmegaSmbReadAhead").apply { isDaemon = true }
        }
    }
}
