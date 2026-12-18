package com.sinjunyoung.omega.ui.gpu

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.gpu.AdrenoPick
import com.sinjunyoung.omega.gpu.GpuDriver
import com.sinjunyoung.omega.gpu.GpuDriverChoice
import com.sinjunyoung.omega.gpu.GpuDriverChoices
import com.sinjunyoung.omega.gpu.GpuDrivers
import com.sinjunyoung.omega.gpu.GpuVendor
import com.sinjunyoung.omega.gpu.RemoteGpuDriver
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.common.ScopeHeader
import com.sinjunyoung.omega.ui.common.ScopeTabs
import com.sinjunyoung.omega.ui.common.SidePanel
import com.sinjunyoung.omega.ui.common.pressable
import com.sinjunyoung.omega.ui.common.scopeLabel
import com.sinjunyoung.omega.ui.home.ConfirmDialog
import com.sinjunyoung.omega.ui.home.focusBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.ui.common.BusyBar

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun GpuDriverScreen(scopes: List<SettingScope>, gameTitle: String?, currentInfo: String?, inGame: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val drivers = remember { GpuDrivers(context) }
    val choices = remember { GpuDriverChoices(context) }
    val coroutines = rememberCoroutineScope()
    var scope by remember { mutableStateOf(scopes.first()) }
    var revision by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf(emptyList<GpuDriver>()) }
    var remote by remember { mutableStateOf<List<RemoteGpuDriver>?>(null) }
    var remoteFailed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var deleting by remember { mutableStateOf<GpuDriver?>(null) }
    var showOthers by remember { mutableStateOf(false) }
    val own = remember(scope, revision) { choices.choice(scope) }
    val inherited = remember(scope, revision) { choices.inherited(scope) }
    val firstFocus = remember { FocusRequester() }
    val installedMessage = stringResource(R.string.gpu_installed_toast)
    val failedMessage = stringResource(R.string.gpu_install_failed)
    val restartMessage = stringResource(R.string.gpu_restart)

    LaunchedEffect(revision) {
        installed = withContext(Dispatchers.IO) { drivers.usable() }
    }
    LaunchedEffect(Unit) {
        runCatching { firstFocus.requestFocus() }
        if (drivers.supported) {
            remote = withContext(Dispatchers.IO) { runCatching { drivers.remote() }.getOrNull() }
            remoteFailed = remote == null
        }
    }

    fun choose(choice: GpuDriverChoice?) {
        choices.setChoice(scope, choice)
        revision++
        if (inGame) {
            Toast.makeText(context, restartMessage, Toast.LENGTH_SHORT).show()
        }
    }

    fun install(name: String, block: suspend () -> GpuDriver) {
        if (busy != null) {
            return
        }
        busy = name
        progress = null
        coroutines.launch {
            val result = runCatching { block() }
            busy = null
            progress = null
            result.onSuccess { driver ->
                Toast.makeText(context, installedMessage.format(driver.name), Toast.LENGTH_SHORT).show()
                choose(GpuDriverChoice.Custom(driver.id))
            }.onFailure {
                Log.e("OmegaGpu", "Driver install failed", it)
                Toast.makeText(context, "$failedMessage: ${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "driver.zip"
            install(name) {
                val stream = context.contentResolver.openInputStream(uri) ?: throw java.io.IOException("Cannot open $uri")
                drivers.install(stream, name)
            }
        }
    }

    BackHandler(onBack = onClose)

    SidePanel(docked = inGame, onOutside = onClose) {
        ScopeHeader(title = stringResource(R.string.gpu_title), scope = scope, gameTitle = gameTitle, onBack = onClose)
        if (scopes.size > 1) {
            ScopeTabs(scopes = scopes, selected = scope, onSelect = { scope = it })
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "hint") {
                Text(
                    stringResource(R.string.gpu_vulkan_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (currentInfo != null) {
                item(key = "current") {
                    Text(
                        stringResource(R.string.gpu_current, currentInfo),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            item(key = "device") {
                val gpu = drivers.device
                val family = gpu.vendor?.label ?: stringResource(R.string.gpu_device_other)
                Text(
                    stringResource(R.string.gpu_device, gpu.name?.let { "$it ($family)" } ?: family),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (!drivers.supported) {
                item(key = "unsupported") {
                    Text(
                        stringResource(if (drivers.device.vendor == GpuVendor.Mali) R.string.gpu_unsupported_mali else R.string.gpu_unsupported),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(4.dp),
                    )
                }
                return@LazyColumn
            }
            item(key = "auto") {
                val subtitle = if (scope == SettingScope.Global) {
                    stringResource(R.string.gpu_auto_global)
                } else {
                    val owner = inherited.owner
                    val ownerName = if (owner != null) scopeLabel(owner) else stringResource(R.string.scope_global)
                    stringResource(R.string.gpu_auto_inherit, ownerName, driverName(inherited.choice, installed))
                }
                OptionRow(stringResource(R.string.gpu_auto), subtitle, own == null, Modifier.focusRequester(firstFocus)) { choose(null) }
            }
            item(key = "system") {
                OptionRow(stringResource(R.string.gpu_system), stringResource(R.string.gpu_system_hint), own == GpuDriverChoice.System) {
                    choose(GpuDriverChoice.System)
                }
            }
            if (installed.isNotEmpty()) {
                item(key = "installed-title") { SectionTitle(stringResource(R.string.gpu_installed)) }
                items(installed, key = { "driver-${it.id}" }) { driver ->
                    val selected = own == GpuDriverChoice.Custom(driver.id)
                    OptionRow(
                        title = driver.name,
                        subtitle = listOf(driver.version, driver.libraryName).filter { it.isNotBlank() }.joinToString(" · "),
                        selected = selected,
                        action = stringResource(R.string.gpu_delete),
                        onAction = { deleting = driver },
                    ) { choose(GpuDriverChoice.Custom(driver.id)) }
                }
            }
            item(key = "add-title") { SectionTitle(stringResource(R.string.gpu_add)) }
            busy?.let { name ->
                item(key = "busy") {
                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp)) {
                        Text(stringResource(R.string.gpu_installing, name), style = MaterialTheme.typography.bodySmall)
                        val value = progress
                        if (value == null) {
                            BusyBar(modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            item(key = "file") {
                OptionRow(stringResource(R.string.gpu_add_file), stringResource(R.string.gpu_add_file_hint), selected = null) {
                    picker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                }
            }
            val mali = drivers.device.vendor == GpuVendor.Mali
            item(key = "remote-title") {
                SectionTitle(if (mali) stringResource(R.string.gpu_download_mali) else stringResource(R.string.gpu_download, GpuVendor.Adreno.repository))
            }
            // MaliSX2 has one pack for every Mali GPU, so only its newest release is offered.
            // Adreno gets the Turnip build its generation should use first; the rest wait under "other drivers".
            val list = if (mali) remote?.take(1) else remote
            val pick = if (mali) list?.firstOrNull() else list?.let { AdrenoPick.choose(drivers.device, it) }
            val others = if (mali || list == null) emptyList() else list.filter { it != pick }
            fun size(entry: RemoteGpuDriver) = if (entry.size > 0) "%.1f MB".format(entry.size / 1048576f) else ""
            when {
                list == null && !remoteFailed -> item(key = "remote-loading") {
                    Text(stringResource(R.string.gpu_loading), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp))
                }
                list == null -> item(key = "remote-failed") {
                    Text(stringResource(R.string.gpu_list_failed), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
                }
                else -> {
                    if (pick != null) {
                        item(key = "remote-pick") {
                            val title = if (mali) {
                                stringResource(R.string.gpu_mali_latest)
                            } else {
                                stringResource(R.string.gpu_recommended, pick.name, AdrenoPick.model(drivers.device.name)?.let { "Adreno $it" } ?: GpuVendor.Adreno.label)
                            }
                            OptionRow(
                                title = title,
                                subtitle = listOf(if (mali) pick.name else "", pick.published, size(pick)).filter { it.isNotEmpty() }.joinToString(" · "),
                                selected = null,
                            ) {
                                install(pick.name) { drivers.download(pick) { value -> progress = value } }
                            }
                        }
                    } else if (!mali) {
                        item(key = "remote-no-pick") {
                            Text(stringResource(R.string.gpu_no_recommendation), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                        }
                    }
                    if (others.isNotEmpty()) {
                        item(key = "remote-others") {
                            OptionRow(
                                title = stringResource(if (showOthers) R.string.gpu_others_hide else R.string.gpu_others_show, others.size),
                                subtitle = stringResource(R.string.gpu_others_hint),
                                selected = null,
                            ) { showOthers = !showOthers }
                        }
                        if (showOthers) {
                            items(others, key = { "remote-${it.url}" }) { entry ->
                                OptionRow(
                                    title = entry.name,
                                    subtitle = listOf(entry.published, size(entry)).filter { it.isNotEmpty() }.joinToString(" · "),
                                    selected = null,
                                ) {
                                    install(entry.name) { drivers.download(entry) { value -> progress = value } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { driver ->
        ConfirmDialog(
            title = stringResource(R.string.gpu_delete),
            message = stringResource(R.string.gpu_delete_confirm, driver.name),
            onConfirm = {
                drivers.delete(driver)
                revision++
            },
            onDismiss = { deleting = null },
        )
    }
}

@Composable
private fun driverName(choice: GpuDriverChoice?, installed: List<GpuDriver>): String = when (choice) {
    null, GpuDriverChoice.System -> stringResource(R.string.gpu_system)
    is GpuDriverChoice.Custom -> installed.firstOrNull { it.id == choice.id }?.name ?: stringResource(R.string.gpu_system)
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    selected: Boolean?,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val active = selected == true
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .weight(1f)
                .heightIn(min = 60.dp)
                .focusBorder(focused, corner = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (active) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.45f))
                .pressable(interaction, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            if (selected != null) {
                RadioButton(selected = active, onClick = null)
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                Text("＋", style = MaterialTheme.typography.titleMedium, color = colors.primary, modifier = Modifier.padding(horizontal = 10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (active) colors.onPrimaryContainer else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (action != null && onAction != null) {
            val actionInteraction = remember { MutableInteractionSource() }
            val actionFocused by actionInteraction.collectIsFocusedAsState()
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .heightIn(min = 44.dp)
                    .widthIn(min = 56.dp)
                    .focusBorder(actionFocused, corner = 22.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.errorContainer)
                    .pressable(actionInteraction, onClick = onAction)
                    .padding(horizontal = 12.dp),
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = colors.onErrorContainer)
            }
        }
    }
}
