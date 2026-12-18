package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.home.TileSize
import com.sinjunyoung.omega.net.NetShare

@Composable
fun LibraryFoldersDialog(
    folders: List<String>,
    networks: List<NetShare>,
    onAdd: () -> Unit,
    onAddNetwork: () -> Unit,
    onRemove: (String) -> Unit,
    onRemoveNetwork: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_folders_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (folders.isEmpty() && networks.isEmpty()) {
                    Text(stringResource(R.string.home_folders_empty))
                }
                for (folder in folders) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(folder, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onRemove(folder) }) { Text(stringResource(R.string.home_folder_remove)) }
                    }
                }
                for (network in networks) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(network.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onRemoveNetwork(network.id) }) { Text(stringResource(R.string.home_folder_remove)) }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onAddNetwork) { Text(stringResource(R.string.home_add_network)) }
                TextButton(onClick = onAdd) { Text(stringResource(R.string.home_add_folder)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}

@Composable
fun TileSizeDialog(current: TileSize, onPick: (TileSize) -> Unit, onDismiss: () -> Unit) {
    val labels = mapOf(
        TileSize.SMALL to stringResource(R.string.home_tile_small),
        TileSize.NORMAL to stringResource(R.string.home_tile_normal),
        TileSize.LARGE to stringResource(R.string.home_tile_large),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_tile_size)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                for (size in TileSize.entries) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        RadioButton(selected = size == current, onClick = {
                            onPick(size)
                            onDismiss()
                        })
                        Text(labels.getValue(size))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}

@Composable
fun PermissionDialog(onAllow: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_permission_title)) },
        text = { Text(stringResource(R.string.home_permission_message), modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onAllow()
            }) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
