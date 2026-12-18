package com.sinjunyoung.omega.net

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.annotation.Keep

/**
 * Real file descriptors for files on a share, for native code: the cores (through
 * libomega_netfs.so, which hands these out when a core opens a `/omega-net/...` path) and the
 * CHD probe.
 *
 * Each is a StorageManager proxy fd: the kernel sends its reads here, and they are served from the
 * file's [NetFile] block cache. Android lets an app read, seek and fstat such an fd but not open it
 * again by path or mmap it, so a core that does either cannot run a game in place.
 */
@Keep
object NetFds {
    private const val TAG = "OmegaNetFs"
    private const val STAT_TTL_MS = 10_000L

    @Volatile
    private var context: Context? = null

    fun init(context: Context) {
        this.context = context.applicationContext
        Smb.init(context)
    }

    /** A detached fd reading [path], or a negative errno. Called from native code on any thread. */
    @JvmStatic
    @Keep
    fun open(path: String): Int {
        val context = context ?: return -OsConstants.EIO
        val (id, relative) = NetPaths.split(path) ?: return -OsConstants.ENOENT
        val share = Smb.shareOf(id) ?: return -OsConstants.ENOENT
        val file = try {
            Smb.open(share, relative, urgent = true)
        } catch (e: com.hierynomus.mssmb2.SMBApiException) {
            Log.w(TAG, "open $path: ${e.status}")
            return -OsConstants.ENOENT
        } catch (e: Exception) {
            Log.w(TAG, "open $path: ${e.message}")
            return -OsConstants.EIO
        }
        // One thread per open file: a core reading two files at once (a disc and its index) is not
        // held up by the other one's network reads.
        val thread = HandlerThread("OmegaNetFd").apply { start() }
        return try {
            val storage = context.getSystemService(StorageManager::class.java)
            val descriptor = storage.openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_READ_ONLY,
                Callback(file, path, thread),
                Handler(thread.looper),
            )
            Log.i(TAG, "open $path (${file.length} bytes)")
            descriptor.detachFd()
        } catch (e: Exception) {
            Log.w(TAG, "proxy fd for $path: ${e.message}")
            file.close()
            thread.quitSafely()
            -OsConstants.EIO
        }
    }

    private class Stat(val time: Long, val value: LongArray?)

    private val stats = java.util.concurrent.ConcurrentHashMap<String, Stat>()

    /**
     * [directory 0/1, size, modified ms] of [path], or null when there is nothing there. Called from
     * native code; cores ask the same path several times while loading, so answers are kept briefly.
     */
    /**
     * [directory 0/1, size, modified ms] of [path], or null when there is nothing there. Called from
     * native code; cores ask the same path several times while loading, so answers are kept briefly.
     * Only answers the server gave are kept: a failed request is tried again on the next call.
     */
    @JvmStatic
    @Keep
    fun stat(path: String): LongArray? {
        val now = android.os.SystemClock.elapsedRealtime()
        stats[path]?.takeIf { now - it.time < STAT_TTL_MS }?.let { return it.value }
        val (id, relative) = NetPaths.split(path) ?: return null
        val share = Smb.shareOf(id) ?: return null
        val entry = try {
            Smb.stat(share, relative, urgent = true)
        } catch (e: Exception) {
            Log.w(TAG, "stat $path: ${e.message}")
            return null
        }
        val value = entry?.let { longArrayOf(if (it.directory) 1 else 0, it.length, it.modified) }
        if (stats.size > 256) {
            stats.clear()
        }
        stats[path] = Stat(now, value)
        return value
    }

    private class Callback(private val file: NetFile, private val path: String, private val thread: HandlerThread) : ProxyFileDescriptorCallback() {
        override fun onGetSize(): Long = file.length

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int = try {
            var done = 0
            while (done < size) {
                val read = file.read(offset + done, data, done, size - done)
                if (read <= 0) {
                    break
                }
                done += read
            }
            done
        } catch (e: Exception) {
            Log.w(TAG, "read $path at $offset: ${e.message}")
            throw ErrnoException("read", OsConstants.EIO)
        }

        override fun onRelease() {
            file.close()
            thread.quitSafely()
        }
    }
}
