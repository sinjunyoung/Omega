package com.sinjunyoung.omega.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.CoreDescriptor
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomEntry

val selectableSystems: List<GameSystem>
    get() = GameSystem.entries.filter { CoreRegistry.coresFor(it).size > 1 }

@Composable
fun SystemCoresDialog(choices: CoreChoices, onPick: (GameSystem) -> Unit, onDismiss: () -> Unit) {
    val actions = selectableSystems.map { system ->
        val core = choices.systemDefault(system)
        MenuAction("${stringResource(system.shortNameRes)} · ${core?.displayName.orEmpty()}") { onPick(system) }
    }
    ActionMenuDialog(stringResource(R.string.home_cores), actions, onDismiss = onDismiss)
}

@Composable
fun SystemCorePickerDialog(choices: CoreChoices, system: GameSystem, onDismiss: () -> Unit) {
    val chosen = choices.systemChoice(system)
    val automatic = choices.automatic(system)
    val automaticLabel = mark(chosen == null, stringResource(R.string.core_automatic, automatic?.displayName.orEmpty()))
    val actions = listOf(MenuAction(automaticLabel) { choices.setSystemChoice(system, null) }) +
        coreActions(choices, system, chosen) { choices.setSystemChoice(system, it) }
    ActionMenuDialog(
        title = stringResource(system.shortNameRes),
        actions = actions,
        subtitle = biosNote(choices, system, automatic),
        onDismiss = onDismiss,
    )
}

@Composable
fun GameCorePickerDialog(choices: CoreChoices, rom: RomEntry, title: String, onDismiss: () -> Unit) {
    val chosen = choices.gameChoice(rom)
    val fallback = choices.systemDefault(rom.system, rom)
    val defaultLabel = mark(chosen == null, stringResource(R.string.core_system_default, fallback?.displayName.orEmpty()))
    val actions = listOf(MenuAction(defaultLabel) { choices.setGameChoice(rom, null) }) +
        coreActions(choices, rom.system, chosen, rom) { choices.setGameChoice(rom, it) }
    ActionMenuDialog(title = title, actions = actions, subtitle = stringResource(R.string.home_core_pick), onDismiss = onDismiss)
}

@Composable
private fun coreActions(
    choices: CoreChoices,
    system: GameSystem,
    chosen: CoreDescriptor?,
    rom: RomEntry? = null,
    onPick: (CoreDescriptor) -> Unit,
): List<MenuAction> {
    val recommended = CoreRegistry.recommendedFor(system)
    return CoreRegistry.coresFor(system).map { core ->
        var label = core.displayName
        if (core == recommended) {
            label = stringResource(R.string.core_recommended, label)
        }
        if (!choices.isUsable(core, rom)) {
            label = stringResource(R.string.core_needs_bios, label)
        }
        MenuAction(mark(core == chosen, label)) { onPick(core) }
    }
}

@Composable
private fun biosNote(choices: CoreChoices, system: GameSystem, automatic: CoreDescriptor?): String? {
    val recommended = CoreRegistry.recommendedFor(system) ?: return null
    if (automatic == null || automatic == recommended || choices.isUsable(recommended)) {
        return null
    }
    return stringResource(R.string.core_bios_missing, automatic.displayName)
}

private fun mark(selected: Boolean, label: String): String = if (selected) "✓ $label" else label
