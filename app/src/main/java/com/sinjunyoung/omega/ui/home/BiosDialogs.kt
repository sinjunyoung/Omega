package com.sinjunyoung.omega.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.BiosFile
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.NeoGeoBios

@Composable
fun PlatformBiosDialog(
    system: GameSystem,
    files: List<BiosFile>,
    isPresent: (BiosFile) -> Boolean,
    neoGeo: NeoGeoBios?,
    onAdd: () -> Unit,
    onNeoGeo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val actions = mutableListOf<MenuAction>()
    if (neoGeo != null) {
        actions += MenuAction(stringResource(R.string.bios_neogeo_value, stringResource(neoGeo.labelRes)), onNeoGeo)
    }
    for (file in files) {
        val note = file.noteRes?.let { " · ${stringResource(it)}" }.orEmpty()
        val status = stringResource(if (isPresent(file)) R.string.bios_present else R.string.bios_missing)
        actions += MenuAction("$status  ${file.fileName}$note", onAdd)
    }
    actions += MenuAction(stringResource(R.string.bios_add_files), onAdd)
    ActionMenuDialog(
        title = stringResource(R.string.bios_settings_title, stringResource(system.shortNameRes)),
        actions = actions,
        subtitle = if (files.isEmpty()) stringResource(R.string.bios_none_needed) else stringResource(R.string.bios_settings_hint),
        onDismiss = onDismiss,
    )
}

@Composable
fun NeoGeoBiosDialog(
    title: String,
    current: NeoGeoBios?,
    platformDefault: NeoGeoBios?,
    onPick: (NeoGeoBios?) -> Unit,
    onDismiss: () -> Unit,
) {
    val actions = mutableListOf<MenuAction>()
    if (platformDefault != null) {
        val label = stringResource(R.string.bios_neogeo_platform_default, stringResource(platformDefault.labelRes))
        actions += MenuAction(check(current == null, label)) { onPick(null) }
    }
    for (bios in NeoGeoBios.entries) {
        actions += MenuAction(check(current == bios, stringResource(bios.labelRes))) { onPick(bios) }
    }
    ActionMenuDialog(title = title, actions = actions, subtitle = stringResource(R.string.bios_neogeo), onDismiss = onDismiss)
}

private fun check(selected: Boolean, label: String): String = if (selected) "✓ $label" else label
