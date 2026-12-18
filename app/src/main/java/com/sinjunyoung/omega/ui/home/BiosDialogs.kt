package com.sinjunyoung.omega.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.BiosFile
import com.sinjunyoung.omega.core.GameSystem

@Composable
fun PlatformBiosDialog(
    system: GameSystem,
    files: List<BiosFile>,
    isPresent: (BiosFile) -> Boolean,
    onAdd: () -> Unit,
    onDismiss: () -> Unit,
) {
    val actions = mutableListOf<MenuAction>()
    for (file in files) {
        val note = file.noteRes?.let { " · ${stringResource(it)}" }.orEmpty()
        val status = stringResource(if (isPresent(file)) R.string.bios_present else R.string.bios_missing)
        actions += MenuAction("$status  ${file.fileName}$note", onAdd)
    }
    val keys = BiosCatalog.usesKeys(system)
    actions += MenuAction(stringResource(if (keys) R.string.keys_add_file else R.string.bios_add_files), onAdd)
    ActionMenuDialog(
        title = stringResource(if (keys) R.string.keys_settings_title else R.string.bios_settings_title, stringResource(system.shortNameRes)),
        actions = actions,
        subtitle = when {
            files.isEmpty() -> stringResource(R.string.bios_none_needed)
            keys -> stringResource(R.string.keys_settings_hint)
            else -> stringResource(R.string.bios_settings_hint)
        },
        onDismiss = onDismiss,
    )
}
