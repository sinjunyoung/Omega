package com.sinjunyoung.omega.net

import android.content.Context
import android.util.Log
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.protocol.commons.EnumWithValue
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.IOException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** One entry of a share folder. */
data class NetEntry(val name: String, val directory: Boolean, val length: Long, val modified: Long)

/**
 * SMB2/3 access through smbj: one signed-in session per added share, opened on first use and
 * opened again when the server dropped it (Wi-Fi sleep, server restart).
 */
object Smb {
    private const val TAG = "OmegaSmb"

    private val client by lazy {
        SMBClient(
            SmbConfig.builder()
                .withTimeout(10, TimeUnit.SECONDS)
                .withSoTimeout(10, TimeUnit.SECONDS)
                .build(),
        )
    }

    private class Open(val share: NetShare, val connection: Connection, val session: Session, val disk: DiskShare)

    // No lock here is ever held across network I/O, and the main thread (adding or removing a share)
    // only touches these maps: a stalled server must never freeze the app.
    private val opens = java.util.concurrent.ConcurrentHashMap<String, Open>()

    private val failed = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Exception>>()

    /** One lock per share, held only by background threads while that share is signed in to. */
    private val connecting = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** Closing a session talks to the server (tree disconnect, logoff): done here, off every caller. */
    private val closer = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "OmegaSmbClose").apply { isDaemon = true }
    }

    private const val RETRY_MS = 30_000L
    private const val SLOW_MS = 2_000L
    private const val KEEPALIVE_S = 60L
    private const val PING_TIMEOUT_S = 10L

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        startKeepAlive()
    }

    private val keepAlive = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "OmegaSmbKeepAlive").apply { isDaemon = true }
    }

    @Volatile
    private var keepAliveStarted = false

    /**
     * Keeps the open sessions alive as Windows does: an SMB2 ECHO to each server every minute, so a
     * NAS or router does not drop a session left idle while a game runs. A server that does not answer
     * is signed in to again right then, not when the next game or scan needs it.
     */
    private fun startKeepAlive() {
        if (keepAliveStarted) {
            return
        }
        keepAliveStarted = true
        keepAlive.scheduleWithFixedDelay({ runCatching { ping() } }, KEEPALIVE_S, KEEPALIVE_S, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun ping() {
        val current = opens.values.toList()
        for (open in current) {
            val alive = try {
                val connection = open.connection
                connection.isConnected && open.disk.isConnected &&
                    connection.send<com.hierynomus.mssmb2.SMB2Packet>(com.hierynomus.mssmb2.messages.SMB2Echo(connection.negotiatedProtocol.dialect))
                        .get(PING_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS) != null
            } catch (e: Exception) {
                Log.w(TAG, "${open.share.label}: keep-alive failed: ${e.javaClass.simpleName}: ${e.message}")
                false
            }
            if (!alive) {
                drop(open.share.id, open)
                val share = shareOf(open.share.id) ?: continue
                runCatching { session(share, urgent = true) }
                    .onSuccess { Log.i(TAG, "${share.label}: signed in again after a dropped session") }
            }
        }
    }

    /** Where local copies of network files go (AppPaths.network). */
    fun cacheRoot(): java.io.File? = appContext?.let { java.io.File(it.cacheDir, "network") }

    @Volatile
    private var known: List<NetShare>? = null

    /** The added share a virtual path belongs to. */
    fun shareOf(id: String): NetShare? {
        val shares = known ?: appContext?.let { NetShares(it).all() }?.also { known = it } ?: return null
        return shares.firstOrNull { it.id == id }
    }

    /** Called when the added shares changed: closes the sessions of shares no longer in [keep]. */
    fun forget(keep: Set<String>) {
        known = null
        failed.clear()
        opens.keys.filter { it !in keep }.forEach { id -> opens.remove(id)?.let(::closeLater) }
    }

    /** Signs in to [share] and lists its folder, to check what the user typed. */
    fun test(share: NetShare): List<NetEntry> {
        val open = connect(share)
        try {
            return listIn(open.disk, share.remotePath(""))
        } finally {
            close(open)
        }
    }

    fun list(share: NetShare, relative: String): List<NetEntry> = withShare(share) { listIn(it, share.remotePath(relative)) }

    /** The entry at [relative], or null when there is none. */
    fun stat(share: NetShare, relative: String, urgent: Boolean = false): NetEntry? = withShare(share, urgent) { disk ->
        val path = share.remotePath(relative)
        if (path.isEmpty()) {
            return@withShare NetEntry(share.share, true, 0, 0)
        }
        val info = try {
            disk.getFileInformation(path)
        } catch (e: com.hierynomus.mssmb2.SMBApiException) {
            return@withShare null
        }
        NetEntry(
            name = path.substringAfterLast('/'),
            directory = EnumWithValue.EnumUtils.isSet(info.basicInformation.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
            length = info.standardInformation.endOfFile,
            modified = info.basicInformation.lastWriteTime.toEpochMillis(),
        )
    }

    /** Opens [relative] for reading; reads go through the returned file's block cache. */
    fun open(share: NetShare, relative: String, urgent: Boolean = false): NetFile = NetFile(share, relative, urgent)

    internal class Handle(val file: com.hierynomus.smbj.share.File, val length: Long)

    internal fun openHandle(share: NetShare, relative: String, urgent: Boolean = false): Handle = withShare(share, urgent) { disk ->
        val file = disk.openFile(
            share.remotePath(relative),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
        Handle(file, file.getFileInformation(FileStandardInformation::class.java).endOfFile)
    }

    /** Runs [action] on the share's session, signing in again once when the old session is gone. */
    private fun <T> withShare(share: NetShare, urgent: Boolean = false, action: (DiskShare) -> T): T {
        val started = System.currentTimeMillis()
        val first = session(share, urgent)
        val waited = System.currentTimeMillis() - started
        if (waited > SLOW_MS) {
            Log.w(TAG, "${share.label}: waited $waited ms for the session")
        }
        return try {
            action(first.disk)
        } catch (e: Exception) {
            if (!isDisconnect(e, first)) {
                throw e
            }
            Log.w(TAG, "${share.label}: reconnecting after ${e.javaClass.simpleName}: ${e.message}")
            drop(share.id, first)
            action(session(share, urgent).disk)
        }
    }

    // An SMBApiException is the server's answer (no such file, access denied): the session is fine.
    private fun isDisconnect(e: Exception, open: Open): Boolean = when {
        e is com.hierynomus.mssmb2.SMBApiException -> false
        !open.connection.isConnected || !open.disk.isConnected -> true
        else -> e is com.hierynomus.protocol.transport.TransportException ||
            e.cause is com.hierynomus.protocol.transport.TransportException ||
            e is com.hierynomus.smbj.common.SMBRuntimeException
    }

    /** [urgent]: a game being opened, which tries the server even while it is in the wait after a failure. */
    private fun session(share: NetShare, urgent: Boolean = false): Open {
        opens[share.id]?.takeIf { usable(it, share) }?.let { return it }
        synchronized(connecting.getOrPut(share.id) { Any() }) {
            val current = opens[share.id]
            if (current != null && usable(current, share)) {
                return current
            }
            current?.let {
                opens.remove(share.id, it)
                closeLater(it)
            }
            // A server that just did not answer is not tried again for a while: the scan, box art and
            // the home screen would each wait out the connect timeout for every folder of it.
            failed[share.id]?.let { (time, error) ->
                val since = System.currentTimeMillis() - time
                if (since < RETRY_MS && !urgent) {
                    Log.i(TAG, "${share.label}: not trying again ${since / 1000} s after: ${error.message}")
                    throw NetException(NetException.Reason.HOST, error)
                }
            }
            return try {
                connect(share).also {
                    opens[share.id] = it
                    failed.remove(share.id)
                }
            } catch (e: NetException) {
                Log.w(TAG, "${share.label}: cannot connect (${e.reason}): ${e.cause?.javaClass?.simpleName}: ${e.cause?.message}")
                if (e.reason == NetException.Reason.HOST) {
                    failed[share.id] = System.currentTimeMillis() to e
                }
                throw e
            }
        }
    }

    private fun usable(open: Open, share: NetShare): Boolean = open.share == share && open.connection.isConnected && open.disk.isConnected

    private fun drop(id: String, open: Open) {
        opens.remove(id, open)
        closeLater(open)
    }

    private fun closeLater(open: Open) {
        closer.execute { close(open) }
    }

    private fun connect(share: NetShare): Open {
        val connection = try {
            client.connect(share.host)
        } catch (e: IOException) {
            throw NetException(NetException.Reason.HOST, e)
        }
        try {
            // No account: guest, then anonymous, as the share picker (NetDiscovery) signed in.
            val auths = if (share.guest) {
                listOf(AuthenticationContext.guest(), AuthenticationContext.anonymous())
            } else {
                listOf(AuthenticationContext(share.user, share.password.toCharArray(), share.domain.ifEmpty { null }))
            }
            var failure: Exception? = null
            for (auth in auths) {
                val session = try {
                    connection.authenticate(auth)
                } catch (e: Exception) {
                    failure = NetException(NetException.Reason.LOGIN, e)
                    continue
                }
                val disk = try {
                    session.connectShare(share.share) as? DiskShare ?: throw IOException("${share.share} is not a disk share")
                } catch (e: Exception) {
                    runCatching { session.close() }
                    failure = NetException(NetException.Reason.SHARE, e)
                    continue
                }
                Log.i(TAG, "connected ${share.label} (${connection.negotiatedProtocol.dialect})")
                return Open(share, connection, session, disk)
            }
            throw failure ?: NetException(NetException.Reason.LOGIN, IOException("login failed"))
        } catch (e: Exception) {
            runCatching { connection.close() }
            throw e
        }
    }

    private fun close(open: Open) {
        runCatching { open.disk.close() }
        runCatching { open.session.close() }
        runCatching { open.connection.close() }
    }

    private fun listIn(disk: DiskShare, path: String): List<NetEntry> =
        disk.list(path).asSequence()
            .filter { it.fileName != "." && it.fileName != ".." }
            .map(::entryOf)
            .toList()

    private fun entryOf(info: FileIdBothDirectoryInformation) = NetEntry(
        name = info.fileName,
        directory = EnumWithValue.EnumUtils.isSet(info.fileAttributes, FileAttributes.FILE_ATTRIBUTE_DIRECTORY),
        length = info.endOfFile,
        modified = info.lastWriteTime.toEpochMillis(),
    )

    const val BLOCK_SIZE = 1 shl 20
}

/** Why connecting to a share failed, for a message the user can act on. */
class NetException(val reason: Reason, cause: Throwable) : IOException(cause.message, cause) {
    enum class Reason { HOST, LOGIN, SHARE }
}
