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
 * over Wi-Fi each SMB request costs a round trip of a few ms. So reads are served from 1 MiB blocks:
 * the first read of a block fetches all of it, and reading blocks in order fetches the next ones in
 * the background, so a game streaming a disc rarely waits for the network.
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

    @Volatile
    private var closed = false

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
            val sequential = index == lastBlock + 1
            lastBlock = index
            if (sequential) {
                readAhead(index)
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
            }
        } else {
            fetch(index)
        }
        synchronized(lock) {
            blocks[index] = data
        }
        return data
    }

    private fun readAhead(index: Long) {
        val lastIndex = (length - 1) / BLOCK
        for (next in index + 1..minOf(index + READ_AHEAD, lastIndex)) {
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
            try {
                var done = 0
                while (done < size) {
                    val read = handle.file.read(data, start + done, done, size - done)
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
                reopen()
            }
        }
    }

    // The new handle is opened outside the lock (it is network I/O): readers of cached blocks go on meanwhile.
    private fun reopen() {
        val fresh = Smb.openHandle(share, relative, urgent)
        val old = synchronized(lock) {
            handle.also { handle = fresh }
        }
        runCatching { old.file.close() }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            pending.values.forEach { it.cancel(false) }
            pending.clear()
            blocks.clear()
        }
        runCatching { handle.file.close() }
    }

    /** This file as a [ByteSource] for the ROM probes. */
    fun source(): ByteSource = object : ByteSource {
        override val length: Long get() = this@NetFile.length

        override fun read(offset: Long, size: Int): ByteArray = this@NetFile.read(offset, size)

        override fun close() = this@NetFile.close()
    }

    private companion object {
        const val TAG = "OmegaSmb"
        const val BLOCK = Smb.BLOCK_SIZE
        const val MAX_BLOCKS = 16
        const val READ_AHEAD = 2L
        const val WAIT_S = 30L

        val prefetcher = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "OmegaSmbReadAhead").apply { isDaemon = true }
        }
    }
}
