package com.sinjunyoung.omega.ui.home

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.home.HomeItem
import com.sinjunyoung.omega.library.RomEntry
import kotlinx.coroutines.launch

private sealed interface HomeDialog {
    data class GameMenu(val tile: HomeTile.Game, val folderId: String?) : HomeDialog

    data class FolderMenu(val tile: HomeTile.Folder) : HomeDialog

    data class PickFolder(val rom: String) : HomeDialog

    data class NewFolder(val rom: String) : HomeDialog

    data class Rename(val folder: HomeItem.Folder) : HomeDialog

    data class Delete(val rom: String, val title: String) : HomeDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onPlay: (RomEntry) -> Unit) {
    val context = LocalContext.current
    val controller = remember { HomeController(context) }
    val scope = rememberCoroutineScope()

    var openFolderId by remember { mutableStateOf<String?>(null) }
    var dialog by remember { mutableStateOf<HomeDialog?>(null) }
    var movingKey by remember { mutableStateOf<String?>(null) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { controller.refresh() }

    val importDone = stringResource(R.string.home_import_done)
    val importFailed = stringResource(R.string.library_import_failed)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) {
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = controller.import(uris)
            val message = if (result.failed.isEmpty()) importDone.format(result.imported) else importFailed
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun play(rom: String) {
        controller.roms[rom]?.let(onPlay)
    }

    val newFolderName = stringResource(R.string.home_new_folder_name)
    val tiles = controller.layout.items.map { it.toTile(controller.roms) }

    BackHandler(enabled = movingKey != null) { movingKey = null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = { picker.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.library_add_rom))
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = null)
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_auto_folders)) },
                                leadingIcon = { Checkbox(checked = controller.autoSystemFolders, onCheckedChange = null) },
                                onClick = { controller.updateAutoSystemFolders(!controller.autoSystemFolders) },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_group_by_system)) },
                                onClick = {
                                    menuExpanded = false
                                    controller.groupBySystem()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (tiles.isEmpty()) {
                Text(
                    stringResource(R.string.library_empty),
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            } else {
                Column(modifier = Modifier.fillMaxSize()) {
                    if (movingKey != null) {
                        Text(
                            stringResource(R.string.home_move_hint),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    DraggableGrid(
                        tiles = tiles,
                        allowMerge = true,
                        movingKey = movingKey,
                        onOpen = { tile ->
                            when (tile) {
                                is HomeTile.Game -> play(tile.rom)
                                is HomeTile.Folder -> openFolderId = tile.folder.id
                            }
                        },
                        onMenu = { tile ->
                            dialog = when (tile) {
                                is HomeTile.Game -> HomeDialog.GameMenu(tile, null)
                                is HomeTile.Folder -> HomeDialog.FolderMenu(tile)
                            }
                        },
                        onDrop = { dragged, target ->
                            when (target) {
                                DropTarget.End -> controller.move(dragged.key, tiles.size)
                                is DropTarget.Reorder -> controller.move(dragged.key, target.index)
                                is DropTarget.Merge -> if (dragged is HomeTile.Game) {
                                    when (val into = target.target) {
                                        is HomeTile.Game -> controller.merge(dragged.rom, into.rom, newFolderName)
                                        is HomeTile.Folder -> controller.addToFolder(dragged.rom, into.folder.id)
                                    }
                                }
                            }
                        },
                        onMoveStep = { tile, delta ->
                            val index = tiles.indexOfFirst { it.key == tile.key }
                            controller.move(tile.key, (index + delta).coerceIn(0, tiles.size - 1))
                        },
                        onMoveDone = { movingKey = null },
                        modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    )
                }
            }

            val folder = openFolderId?.let { controller.layout.folder(it) }
            if (folder != null) {
                FolderOverlay(
                    folder = folder,
                    roms = controller.roms,
                    onClose = { openFolderId = null },
                    onPlay = ::play,
                    onRename = { dialog = HomeDialog.Rename(folder) },
                    onMenu = { tile -> dialog = HomeDialog.GameMenu(tile, folder.id) },
                    onReorder = { rom, index -> controller.reorderInFolder(folder.id, rom, index) },
                )
            } else if (openFolderId != null) {
                openFolderId = null
            }
        }
    }

    when (val current = dialog) {
        null -> Unit
        is HomeDialog.GameMenu -> {
            val tile = current.tile
            val title = tile.entry?.displayTitle ?: tile.rom
            val playLabel = stringResource(R.string.home_action_play)
            val addLabel = stringResource(R.string.home_add_to_folder)
            val removeLabel = stringResource(R.string.home_action_remove_from_folder)
            val moveLabel = stringResource(R.string.home_action_move)
            val deleteLabel = stringResource(R.string.home_action_delete)
            val actions = mutableListOf(
                MenuAction(playLabel) { play(tile.rom) },
                MenuAction(addLabel) { dialog = HomeDialog.PickFolder(tile.rom) },
            )
            if (current.folderId != null) {
                actions += MenuAction(removeLabel) { controller.removeFromFolder(tile.rom) }
            } else {
                actions += MenuAction(moveLabel) { movingKey = tile.key }
            }
            actions += MenuAction(deleteLabel) { dialog = HomeDialog.Delete(tile.rom, title) }
            val entry = tile.entry
            val status = when {
                entry == null -> null
                entry.identified -> stringResource(R.string.home_match_found, entry.gameCode ?: "CRC")
                entry.gameCode != null -> stringResource(R.string.home_match_missing_code, entry.gameCode)
                else -> stringResource(R.string.home_match_missing)
            }
            ActionMenuDialog(title, actions, subtitle = status) { if (dialog === current) dialog = null }
        }
        is HomeDialog.FolderMenu -> {
            val folder = current.tile.folder
            ActionMenuDialog(
                folder.name,
                listOf(
                    MenuAction(stringResource(R.string.home_action_open)) { openFolderId = folder.id },
                    MenuAction(stringResource(R.string.home_action_rename)) { dialog = HomeDialog.Rename(folder) },
                    MenuAction(stringResource(R.string.home_action_move)) { movingKey = folder.key },
                    MenuAction(stringResource(R.string.home_action_ungroup)) { controller.ungroup(folder.id) },
                ),
            ) { if (dialog === current) dialog = null }
        }
        is HomeDialog.PickFolder -> {
            val currentFolder = controller.layout.folderOf(current.rom)?.id
            val folders = controller.layout.items
                .filterIsInstance<HomeItem.Folder>()
                .filter { it.id != currentFolder }
                .map { it.id to it.name }
            FolderPickerDialog(
                folders = folders,
                onPick = { controller.addToFolder(current.rom, it) },
                onNewFolder = { dialog = HomeDialog.NewFolder(current.rom) },
                onDismiss = { if (dialog === current) dialog = null },
            )
        }
        is HomeDialog.NewFolder -> TextInputDialog(
            title = stringResource(R.string.home_new_folder),
            initial = newFolderName,
            onConfirm = { controller.newFolderWith(current.rom, it) },
            onDismiss = { if (dialog === current) dialog = null },
        )
        is HomeDialog.Rename -> TextInputDialog(
            title = stringResource(R.string.home_action_rename),
            initial = current.folder.name,
            onConfirm = { controller.rename(current.folder.id, it) },
            onDismiss = { if (dialog === current) dialog = null },
        )
        is HomeDialog.Delete -> ConfirmDialog(
            title = stringResource(R.string.home_delete_title),
            message = stringResource(R.string.home_delete_message, current.title),
            onConfirm = { scope.launch { controller.delete(current.rom) } },
            onDismiss = { if (dialog === current) dialog = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderOverlay(
    folder: HomeItem.Folder,
    roms: Map<String, RomEntry>,
    onClose: () -> Unit,
    onPlay: (String) -> Unit,
    onRename: () -> Unit,
    onMenu: (HomeTile.Game) -> Unit,
    onReorder: (String, Int) -> Unit,
) {
    BackHandler(onBack = onClose)
    val tiles = folder.games.map { HomeTile.Game(it, roms[it]) }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Text(folder.name, modifier = Modifier.clickable(onClick = onRename))
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
            DraggableGrid(
                tiles = tiles,
                allowMerge = false,
                movingKey = null,
                onOpen = { tile -> if (tile is HomeTile.Game) onPlay(tile.rom) },
                onMenu = { tile -> if (tile is HomeTile.Game) onMenu(tile) },
                onDrop = { dragged, target ->
                    if (dragged is HomeTile.Game) {
                        when (target) {
                            DropTarget.End -> onReorder(dragged.rom, tiles.size)
                            is DropTarget.Reorder -> onReorder(dragged.rom, target.index)
                            is DropTarget.Merge -> Unit
                        }
                    }
                },
                onMoveStep = { _, _ -> },
                onMoveDone = {},
                modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            )
        }
    }
}
