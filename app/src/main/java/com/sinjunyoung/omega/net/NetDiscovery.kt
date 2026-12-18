package com.sinjunyoung.omega.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/** A computer or NAS on the local network that answers on the SMB port. */
data class NetServer(val address: String, val name: String?)

/**
 * Finds SMB servers on the Wi-Fi or Ethernet network the device is on, without typing an address:
 * every address of the local /24 is tried on TCP 445 at once, and each one that answers is asked
 * its NetBIOS name (what Windows Explorer shows under Network). Then [shares] lists a server's
 * shared folders and [folders] the folders inside one, for picking the library folder.
 */
object NetDiscovery {
    private const val TAG = "OmegaSmb"
    private const val SMB_PORT = 445
    private const val CONNECT_TIMEOUT_MS = 400
    private const val NETBIOS_PORT = 137
    private const val NETBIOS_TIMEOUT_MS = 700

    // STYPE_DISKTREE: a folder share (not a printer or IPC$); special bits (0x80000000 hidden, 0x40000000 temporary) masked off.
    private const val SHARE_TYPE_MASK = 0x0FFFFFFF
    private const val SHARE_DISK = 0

    private val client by lazy {
        SMBClient(SmbConfig.builder().withTimeout(10, TimeUnit.SECONDS).withSoTimeout(10, TimeUnit.SECONDS).build())
    }

    /** Servers on the local network, the device's own address left out, reported as they answer. */
    suspend fun scan(context: Context, onFound: (NetServer) -> Unit): List<NetServer> = withContext(Dispatchers.IO) {
        val own = localAddress(context) ?: return@withContext emptyList()
        val base = own.address.copyOf()
        val gate = Semaphore(64)
        coroutineScope {
            (1..254).filter { it != (base[3].toInt() and 0xFF) }.map { host ->
                async {
                    gate.withPermit {
                        val address = InetAddress.getByAddress(byteArrayOf(base[0], base[1], base[2], host.toByte()))
                        if (!answers(address)) {
                            return@withPermit null
                        }
                        NetServer(address.hostAddress ?: return@withPermit null, netbiosName(address)).also(onFound)
                    }
                }
            }.awaitAll().filterNotNull().sortedBy { it.address.substringAfterLast('.').toIntOrNull() ?: 0 }
        }
    }

    /**
     * The folder shares of [host], for [user] or as guest when it is empty. Throws NetException
     * LOGIN when the server wants an account.
     */
    fun shares(host: String, user: String, password: String): List<String> = session(host, user, password) { session ->
        val transport = SMBTransportFactories.SRVSVC.getTransport(session)
        ServerService(transport).shares1
            .filter { (it.type and SHARE_TYPE_MASK) == SHARE_DISK && !it.netName.endsWith("$") }
            .map { it.netName }
            .sortedBy { it.lowercase() }
    }

    /** Folder names inside [folder] ('/' separated, "" for the root) of a share. */
    fun folders(host: String, share: String, folder: String, user: String, password: String): List<String> =
        session(host, user, password) { session ->
            val disk = session.connectShare(share) as? DiskShare ?: throw java.io.IOException("$share is not a disk share")
            disk.use {
                it.list(folder).filter { info ->
                    info.fileName != "." && info.fileName != ".." && !info.fileName.startsWith(".") &&
                        com.hierynomus.protocol.commons.EnumWithValue.EnumUtils.isSet(
                            info.fileAttributes,
                            com.hierynomus.msfscc.FileAttributes.FILE_ATTRIBUTE_DIRECTORY,
                        )
                }.map { info -> info.fileName }.sortedBy { name -> name.lowercase() }
            }
        }

    private fun <T> session(host: String, user: String, password: String, action: (com.hierynomus.smbj.session.Session) -> T): T {
        val connection = try {
            client.connect(host)
        } catch (e: java.io.IOException) {
            throw NetException(NetException.Reason.HOST, e)
        }
        connection.use {
            // No account: a guest session, then an anonymous one (Samba and most NAS allow one of them).
            val contexts = if (user.isEmpty()) {
                listOf(AuthenticationContext.guest(), AuthenticationContext.anonymous())
            } else {
                listOf(AuthenticationContext(user, password.toCharArray(), null))
            }
            var failure: Exception? = null
            for (auth in contexts) {
                val session = try {
                    connection.authenticate(auth)
                } catch (e: Exception) {
                    failure = e
                    continue
                }
                try {
                    return session.use { action(it) }
                } catch (e: com.hierynomus.mssmb2.SMBApiException) {
                    // Signed in, but this account may not see the shares (anonymous on Windows): try the next one.
                    failure = e
                }
            }
            throw NetException(NetException.Reason.LOGIN, failure ?: java.io.IOException("login failed"))
        }
    }

    private fun answers(address: InetAddress): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(address, SMB_PORT), CONNECT_TIMEOUT_MS) }
        true
    } catch (e: Exception) {
        false
    }

    /** The device's IPv4 address on Wi-Fi or Ethernet. */
    private fun localAddress(context: Context): Inet4Address? {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val networks = manager.allNetworks.filter { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@filter false
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        return networks.firstNotNullOfOrNull { network ->
            manager.getLinkProperties(network)?.linkAddresses
                ?.map { it.address }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress } as? Inet4Address
        }.also { Log.i(TAG, "scanning around ${it?.hostAddress}") }
    }

    /** The NetBIOS workstation name (node status request, NBSTAT), as Windows and Samba answer it. */
    private fun netbiosName(address: InetAddress): String? = try {
        DatagramSocket().use { socket ->
            socket.soTimeout = NETBIOS_TIMEOUT_MS
            val query = nodeStatusQuery()
            socket.send(DatagramPacket(query, query.size, address, NETBIOS_PORT))
            val buffer = ByteArray(1024)
            val packet = DatagramPacket(buffer, buffer.size)
            socket.receive(packet)
            parseNodeStatus(buffer, packet.length)
        }
    } catch (e: Exception) {
        null
    }

    private fun nodeStatusQuery(): ByteArray {
        val header = byteArrayOf(0x4F, 0x4D, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0)
        // The wildcard name "*" padded with NULs, in NetBIOS first-level encoding.
        val name = ByteArray(34)
        name[0] = 32
        val raw = ByteArray(16).also { it[0] = '*'.code.toByte() }
        for (i in 0 until 16) {
            val value = raw[i].toInt() and 0xFF
            name[1 + i * 2] = ('A'.code + (value shr 4)).toByte()
            name[2 + i * 2] = ('A'.code + (value and 0x0F)).toByte()
        }
        name[33] = 0
        return header + name + byteArrayOf(0, 0x21, 0, 1)
    }

    internal fun parseNodeStatus(data: ByteArray, length: Int): String? {
        // Header 12, the echoed name 34, type and class 4, TTL 4, data length 2, then the name count.
        var position = 12 + 34 + 4 + 4 + 2
        if (position >= length) {
            return null
        }
        val count = data[position].toInt() and 0xFF
        position++
        for (i in 0 until count) {
            if (position + 18 > length) {
                break
            }
            val suffix = data[position + 15].toInt() and 0xFF
            val group = (data[position + 16].toInt() and 0x80) != 0
            if (suffix == 0 && !group) {
                return String(data, position, 15, Charsets.ISO_8859_1).trim().ifEmpty { null }
            }
            position += 18
        }
        return null
    }
}
