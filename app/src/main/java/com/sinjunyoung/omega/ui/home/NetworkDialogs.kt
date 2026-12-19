package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.net.NetDiscovery
import com.sinjunyoung.omega.net.NetException
import com.sinjunyoung.omega.net.NetPaths
import com.sinjunyoung.omega.net.NetServer
import com.sinjunyoung.omega.net.NetShare
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface NetStep {
    data object Servers : NetStep

    data class Login(val host: String, val failed: Boolean) : NetStep

    data class Shares(val host: String, val user: String, val password: String, val shares: List<String>) : NetStep

    data class Folders(
        val host: String,
        val user: String,
        val password: String,
        val share: String,
        val path: String,
        val folders: List<String>,
    ) : NetStep
}

/**
 * Adds a Samba shared folder by picking, not typing: servers found on the local network, then a
 * server's shared folders, then a folder inside one. A server that does not let a guest in asks for
 * an account. An address can still be typed (or an smb://server/share/folder address pasted) for a
 * server the scan does not reach.
 */
@Composable
fun NetworkShareDialog(saved: List<NetShare>, onAdd: (NetShare) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<NetStep>(NetStep.Servers) }
    val servers = remember { mutableStateListOf<NetServer>() }
    var scanning by remember { mutableStateOf(false) }
    var scanRound by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var manual by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(scanRound) {
        scanning = true
        servers.clear()
        NetDiscovery.scan(context) { found ->
            scope.launch { if (servers.none { it.address == found.address }) servers += found }
        }
        scanning = false
    }

    // The account last used for a server already added, so it is not typed again for its other folders.
    fun accountFor(host: String): Pair<String, String>? =
        saved.lastOrNull { it.host.equals(host, ignoreCase = true) && it.user.isNotEmpty() }?.let { it.user to it.password }

    fun failureOf(e: Exception): Int = when ((e as? NetException)?.reason) {
        NetException.Reason.HOST -> R.string.network_error_host
        NetException.Reason.LOGIN -> R.string.network_error_login
        NetException.Reason.SHARE -> R.string.network_error_share
        null -> R.string.network_error_folder
    }

    fun openFolder(host: String, account: String, secret: String, share: String, path: String) {
        busy = true
        error = null
        scope.launch {
            try {
                val folders = withContext(Dispatchers.IO) { NetDiscovery.folders(host, share, path, account, secret) }
                step = NetStep.Folders(host, account, secret, share, path, folders)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = failureOf(e)
            }
            busy = false
        }
    }

    fun openServer(host: String, account: String, secret: String, share: String? = null, folder: String = "") {
        busy = true
        error = null
        scope.launch {
            try {
                val shares = withContext(Dispatchers.IO) { NetDiscovery.shares(host, account, secret) }
                step = NetStep.Shares(host, account, secret, shares)
                busy = false
                if (share != null) {
                    openFolder(host, account, secret, share, folder)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetException) {
                busy = false
                if (e.reason == NetException.Reason.LOGIN) {
                    step = NetStep.Login(host, failed = account.isNotEmpty())
                } else {
                    error = failureOf(e)
                }
            } catch (e: Exception) {
                busy = false
                error = failureOf(e)
            }
        }
    }

    fun back() {
        error = null
        when (val current = step) {
            NetStep.Servers -> onDismiss()
            is NetStep.Login -> step = NetStep.Servers
            is NetStep.Shares -> step = NetStep.Servers
            is NetStep.Folders -> if (current.path.isEmpty()) {
                openServer(current.host, current.user, current.password)
            } else {
                openFolder(current.host, current.user, current.password, current.share, current.path.substringBeforeLast('/', ""))
            }
        }
    }

    val current = step
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (current) {
                    NetStep.Servers -> stringResource(R.string.network_add_title)
                    is NetStep.Login -> current.host
                    is NetStep.Shares -> current.host
                    is NetStep.Folders -> "\\\\${current.host}\\${current.share}" + if (current.path.isEmpty()) "" else "\\" + current.path.replace('/', '\\')
                },
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                when (current) {
                    NetStep.Servers -> {
                        Text(
                            stringResource(if (scanning) R.string.network_scanning else if (servers.isEmpty()) R.string.network_none_found else R.string.network_pick_server),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (server in servers) {
                            PickRow(server.name ?: server.address, server.address.takeIf { server.name != null }, enabled = !busy) {
                                val account = accountFor(server.address)
                                user = account?.first.orEmpty()
                                password = account?.second.orEmpty()
                                openServer(server.address, user, password)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = manual,
                                onValueChange = { manual = it },
                                label = { Text(stringResource(R.string.network_host)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(enabled = !busy && manual.isNotBlank(), onClick = {
                                val address = SmbAddress.parse(manual)
                                val host = address?.host ?: manual.trim()
                                val account = accountFor(host)
                                user = account?.first.orEmpty()
                                password = account?.second.orEmpty()
                                if (address != null) {
                                    openServer(host, user, password, address.share.ifEmpty { null }, NetPaths.normalizeFolder(address.folder))
                                } else {
                                    openServer(host, user, password)
                                }
                            }) { Text(stringResource(R.string.network_connect)) }
                        }
                    }
                    is NetStep.Login -> {
                        Text(
                            stringResource(if (current.failed) R.string.network_error_login else R.string.network_login_needed),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (current.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = user,
                            onValueChange = { user = it },
                            label = { Text(stringResource(R.string.network_user_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.network_password)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            stringResource(R.string.network_password_kept),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is NetStep.Shares -> {
                        if (current.shares.isEmpty()) {
                            Text(stringResource(R.string.network_no_shares))
                        }
                        for (share in current.shares) {
                            PickRow(share, null, enabled = !busy) { openFolder(current.host, current.user, current.password, share, "") }
                        }
                    }
                    is NetStep.Folders -> {
                        Text(
                            stringResource(R.string.network_pick_folder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        for (folder in current.folders) {
                            PickRow(folder, null, enabled = !busy) {
                                val path = if (current.path.isEmpty()) folder else "${current.path}/$folder"
                                openFolder(current.host, current.user, current.password, current.share, path)
                            }
                        }
                    }
                }
                if (busy) {
                    Text(stringResource(R.string.network_checking), style = MaterialTheme.typography.bodySmall)
                }
                error?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            when (current) {
                NetStep.Servers -> TextButton(enabled = !scanning && !busy, onClick = { scanRound++ }) { Text(stringResource(R.string.network_rescan)) }
                is NetStep.Login -> TextButton(enabled = !busy && user.isNotBlank(), onClick = { openServer(current.host, user.trim(), password) }) {
                    Text(stringResource(R.string.network_sign_in))
                }
                is NetStep.Shares -> Unit
                is NetStep.Folders -> TextButton(enabled = !busy, onClick = {
                    onAdd(NetShare("", current.host, current.share, current.path, current.user, current.password, ""))
                    onDismiss()
                }) { Text(stringResource(R.string.network_add_here)) }
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = ::back) {
                Text(stringResource(if (current == NetStep.Servers) R.string.common_cancel else R.string.network_back))
            }
        },
    )
}

@Composable
private fun PickRow(title: String, subtitle: String?, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(title, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** smb://server/share/folder, \\server\share\folder or server/share, as copied from a file manager or Explorer. */
internal data class SmbAddress(val host: String, val share: String, val folder: String) {
    companion object {
        fun parse(text: String): SmbAddress? {
            val trimmed = text.trim()
            val body = when {
                trimmed.startsWith("smb://", ignoreCase = true) -> trimmed.substring(6)
                trimmed.startsWith("\\\\") -> trimmed.substring(2)
                trimmed.contains('/') || trimmed.contains('\\') -> trimmed
                else -> return null
            }
            val parts = body.replace('\\', '/').split('/').filter { it.isNotBlank() }
            val host = parts.firstOrNull()?.substringAfterLast('@') ?: return null
            return SmbAddress(host, parts.getOrNull(1).orEmpty(), parts.drop(2).joinToString("/"))
        }
    }
}
