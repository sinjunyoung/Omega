package com.sinjunyoung.omega.ui.updates

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.update.AppUpdater
import com.sinjunyoung.omega.update.CoreStatus
import com.sinjunyoung.omega.update.TaskProgress
import com.sinjunyoung.omega.update.UpdateCenter
import com.sinjunyoung.omega.update.UpdateReport
import com.sinjunyoung.omega.update.UpdateSettings
import com.sinjunyoung.omega.update.UpdateTask
import com.sinjunyoung.omega.ui.common.pressable
import com.sinjunyoung.omega.ui.home.ConfirmDialog
import com.sinjunyoung.omega.ui.home.focusBorder
import com.sinjunyoung.omega.ui.common.BusyBar

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun UpdatesScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { UpdateSettings(context) }
    val appUpdater = remember { AppUpdater(context) }
    val installer = rememberAppInstaller()
    var appAuto by remember { mutableStateOf(settings.appAuto) }
    var coresAuto by remember { mutableStateOf(settings.coresAuto) }
    var gamedbAuto by remember { mutableStateOf(settings.gamedbAuto) }
    var wifiOnly by remember { mutableStateOf(settings.wifiOnly) }
    var shadersAuto by remember { mutableStateOf(settings.shadersAuto) }
    var rollback by remember { mutableStateOf<CoreStatus?>(null) }
    val firstFocus = remember { FocusRequester() }
    val report = UpdateCenter.report
    val running = UpdateCenter.running
    val busy = running != null

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
        if (UpdateCenter.report == null && !UpdateCenter.busy) {
            UpdateCenter.checkNow(context)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Header(version = appUpdater.currentVersion, onBack = onClose)
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (running != null) {
                    item(key = "progress") { ProgressCard(running) }
                }
                item(key = "auto-title") { SectionTitle(stringResource(R.string.update_section_auto)) }
                item(key = "auto-app") {
                    ToggleRow(
                        title = stringResource(R.string.update_auto_app),
                        subtitle = stringResource(if (appUpdater.enabled) R.string.update_auto_app_hint else R.string.update_auto_app_nightly),
                        checked = appAuto && appUpdater.enabled,
                        enabled = appUpdater.enabled,
                        modifier = Modifier.focusRequester(firstFocus),
                    ) {
                        appAuto = !appAuto
                        settings.appAuto = appAuto
                    }
                }
                item(key = "auto-cores") {
                    ToggleRow(stringResource(R.string.update_auto_cores), stringResource(R.string.update_auto_cores_hint), coresAuto) {
                        coresAuto = !coresAuto
                        settings.coresAuto = coresAuto
                    }
                }
                item(key = "auto-gamedb") {
                    ToggleRow(stringResource(R.string.update_auto_gamedb), stringResource(R.string.update_auto_gamedb_hint), gamedbAuto) {
                        gamedbAuto = !gamedbAuto
                        settings.gamedbAuto = gamedbAuto
                    }
                }
                item(key = "auto-shaders") {
                    ToggleRow(stringResource(R.string.update_auto_shaders), stringResource(R.string.update_auto_shaders_hint), shadersAuto) {
                        shadersAuto = !shadersAuto
                        settings.shadersAuto = shadersAuto
                    }
                }
                item(key = "auto-wifi") {
                    ToggleRow(stringResource(R.string.update_wifi_only), stringResource(R.string.update_wifi_only_hint), wifiOnly) {
                        wifiOnly = !wifiOnly
                        settings.wifiOnly = wifiOnly
                    }
                }
                item(key = "status-title") { SectionTitle(stringResource(R.string.update_section_status)) }
                item(key = "check") {
                    StatusRow(
                        title = stringResource(R.string.update_check_now),
                        detail = report?.let { lastChecked(it) } ?: stringResource(R.string.update_never_checked),
                        actions = listOf(Action(stringResource(R.string.update_check), enabled = !busy) { UpdateCenter.checkNow(context) }),
                    )
                }
                if (report != null) {
                    if (appUpdater.enabled) {
                        item(key = "app") {
                            val release = report.app
                            StatusRow(
                                title = stringResource(R.string.update_app),
                                detail = when {
                                    release != null -> stringResource(R.string.update_version_change, appUpdater.currentVersion, release.version)
                                    report.appFailed -> stringResource(R.string.update_check_failed)
                                    else -> stringResource(R.string.update_latest_version, appUpdater.currentVersion)
                                },
                                highlight = release != null,
                                actions = if (release != null) {
                                    listOf(Action(stringResource(R.string.update_install), enabled = !busy) { UpdateCenter.updateApp(context, installer) })
                                } else {
                                    emptyList()
                                },
                            )
                        }
                    }
                    item(key = "gamedb") {
                        StatusRow(
                            title = stringResource(R.string.update_gamedb),
                            detail = gamedbDetail(report),
                            highlight = report.gamedbOutdated,
                            actions = if (report.gamedbOutdated) {
                                listOf(Action(stringResource(R.string.update_update), enabled = !busy) { UpdateCenter.updateGameDb(context) })
                            } else {
                                emptyList()
                            },
                        )
                    }
                    item(key = "shaders") {
                        StatusRow(
                            title = stringResource(R.string.update_shaders),
                            detail = when {
                                report.shadersInstalled == null -> stringResource(R.string.update_shaders_missing)
                                report.shadersRemote == null -> stringResource(R.string.update_check_failed)
                                report.shadersOutdated -> stringResource(R.string.update_gamedb_outdated)
                                else -> stringResource(R.string.update_gamedb_latest)
                            },
                            highlight = report.shadersOutdated,
                            actions = if (report.shadersOutdated) {
                                listOf(Action(stringResource(R.string.update_update), enabled = !busy) { UpdateCenter.updateShaderPack(context) })
                            } else {
                                emptyList()
                            },
                        )
                    }
                    val outdated = report.cores.filter { it.outdated }
                    item(key = "cores") {
                        StatusRow(
                            title = stringResource(R.string.update_cores),
                            detail = when {
                                report.coresFailed -> stringResource(R.string.update_check_failed)
                                report.cores.isEmpty() -> stringResource(R.string.update_cores_none)
                                outdated.isEmpty() -> stringResource(R.string.update_cores_latest, report.cores.size)
                                else -> stringResource(R.string.update_cores_outdated, outdated.size)
                            },
                            highlight = outdated.isNotEmpty(),
                            actions = if (outdated.size > 1) {
                                listOf(Action(stringResource(R.string.update_update_all), enabled = !busy) {
                                    UpdateCenter.updateCores(context, outdated.map { it.source }.toSet())
                                })
                            } else {
                                emptyList()
                            },
                        )
                    }
                    items(report.cores, key = { "core-${it.source.libraryName}" }) { core ->
                        CoreRow(core, busy, onUpdate = { UpdateCenter.updateCores(context, setOf(core.source)) }, onRollback = { rollback = core })
                    }
                }
            }
        }
    }

    rollback?.let { core ->
        ConfirmDialog(
            title = stringResource(R.string.update_rollback_title, core.name),
            message = stringResource(R.string.update_rollback_message),
            onConfirm = { UpdateCenter.rollbackCore(context, core) },
            onDismiss = { rollback = null },
        )
    }
}

private class Action(val label: String, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable
private fun Header(version: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
    ) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .focusBorder(focused, corner = 24.dp)
                .clip(CircleShape)
                .pressable(interaction, onClick = onBack),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(stringResource(R.string.update_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                stringResource(R.string.update_current_version, version),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp),
    )
}

@Composable
private fun ProgressCard(running: TaskProgress) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.primaryContainer)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(updateTaskLabel(running), style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer)
        Spacer(modifier = Modifier.height(8.dp))
        val progress = running.progress
        if (progress == null) {
            BusyBar(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .focusBorder(focused, corner = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.45f))
            .pressable(interaction, enabled = enabled, onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f),
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun StatusRow(title: String, detail: String, actions: List<Action>, highlight: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.45f))
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = if (highlight) colors.primary else colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        actions.forEach { ActionChip(it) }
    }
}

@Composable
private fun CoreRow(core: CoreStatus, busy: Boolean, onUpdate: () -> Unit, onRollback: () -> Unit) {
    val systems = core.systems.map { stringResource(it.shortNameRes) }.joinToString(" · ")
    val detail = when {
        core.remote == null -> stringResource(R.string.update_core_unknown, systems)
        core.outdated -> stringResource(R.string.update_core_outdated, systems)
        else -> stringResource(R.string.update_core_latest, systems)
    }
    val actions = buildList {
        if (core.outdated) {
            add(Action(stringResource(R.string.update_update), enabled = !busy, onClick = onUpdate))
        }
        if (core.hasBackup) {
            add(Action(stringResource(R.string.update_rollback), enabled = !busy, onClick = onRollback))
        }
    }
    StatusRow(title = core.name, detail = detail, actions = actions, highlight = core.outdated)
}

@Composable
private fun ActionChip(action: Action) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(start = 6.dp)
            .heightIn(min = 40.dp)
            .widthIn(min = 64.dp)
            .focusBorder(focused, corner = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (action.enabled) colors.primary else colors.onSurface.copy(alpha = 0.12f))
            .pressable(interaction, enabled = action.enabled, onClick = action.onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            action.label,
            style = MaterialTheme.typography.labelLarge,
            color = if (action.enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.45f),
        )
    }
}

@Composable
fun updateTaskLabel(running: TaskProgress): String {
    val percent = running.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
    return when (running.task) {
        UpdateTask.Check -> stringResource(R.string.update_task_check)
        UpdateTask.GameDb -> stringResource(R.string.update_task_gamedb) + percent
        UpdateTask.Core -> stringResource(R.string.update_task_core, running.name.orEmpty()) + percent
        UpdateTask.App -> stringResource(R.string.update_task_app, running.name.orEmpty()) + percent
        UpdateTask.ShaderPack -> stringResource(R.string.update_task_shaders) + percent
    }
}

@Composable
private fun gamedbDetail(report: UpdateReport): String = when {
    report.gamedbRemote == null -> stringResource(R.string.update_check_failed)
    report.gamedbInstalled == null -> stringResource(R.string.update_gamedb_missing)
    report.gamedbOutdated -> stringResource(R.string.update_gamedb_outdated)
    else -> stringResource(R.string.update_gamedb_latest)
}

@Composable
private fun lastChecked(report: UpdateReport): String =
    stringResource(R.string.update_last_checked, DateUtils.getRelativeTimeSpanString(report.checkedAt).toString())
