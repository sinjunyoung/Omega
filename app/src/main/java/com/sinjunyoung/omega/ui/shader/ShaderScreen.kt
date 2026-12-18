package com.sinjunyoung.omega.ui.shader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.shader.LoadedShader
import com.sinjunyoung.omega.shader.ShaderChoice
import com.sinjunyoung.omega.shader.ShaderChoices
import com.sinjunyoung.omega.shader.ShaderEntry
import com.sinjunyoung.omega.shader.ShaderLoader
import com.sinjunyoung.omega.shader.ShaderPack
import com.sinjunyoung.omega.shader.ShaderParameter
import com.sinjunyoung.omega.shader.ShaderPreset
import com.sinjunyoung.omega.shader.ShaderPresetParser
import com.sinjunyoung.omega.shader.ShaderSlot
import com.sinjunyoung.omega.ui.common.ScopeHeader
import com.sinjunyoung.omega.ui.common.ScopeTabs
import com.sinjunyoung.omega.ui.common.pressable
import com.sinjunyoung.omega.ui.common.scopeLabel
import com.sinjunyoung.omega.ui.home.focusBorder
import com.sinjunyoung.omega.update.UpdateCenter
import com.sinjunyoung.omega.update.UpdateTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt
import com.sinjunyoung.omega.ui.common.BusyBar

interface ShaderLive {
    fun apply(shader: LoadedShader?)

    fun setParameter(name: String, value: Float)

    suspend fun error(): String?
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ShaderScreen(scopes: List<SettingScope>, gameTitle: String?, live: ShaderLive?, onClose: () -> Unit) {
    val context = LocalContext.current
    val choices = remember { ShaderChoices(context) }
    val pack = remember { ShaderPack(context) }
    val coroutines = rememberCoroutineScope()
    var scope by remember { mutableStateOf(scopes.first()) }
    var slot by remember { mutableStateOf(ShaderSlot.Main) }
    var revision by remember { mutableIntStateOf(0) }
    var folder by remember { mutableStateOf("") }
    var editingParameters by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val packRevision = UpdateCenter.shaderPackRevision
    val installed = remember(packRevision) { pack.installed }
    val own = remember(scope, slot, revision) { choices.choice(scope, slot) }
    val inherited = remember(scope, slot, revision) { choices.inherited(scope, slot) }
    val values = remember(scope, slot, revision) { choices.parameters(scope, slot) }
    val ownPreset = (own as? ShaderChoice.Preset)?.path
    val firstFocus = remember { FocusRequester() }

    val entries by produceState(emptyList<ShaderEntry>(), folder, installed, packRevision) {
        value = if (installed) withContext(Dispatchers.IO) { pack.list(folder) } else emptyList()
    }
    val featured by produceState(emptyList<ShaderEntry>(), installed, packRevision) {
        value = if (installed) withContext(Dispatchers.IO) { pack.featured() } else emptyList()
    }
    val preset by produceState<ShaderPreset?>(null, ownPreset, packRevision) {
        value = ownPreset?.let { path -> withContext(Dispatchers.IO) { runCatching { ShaderPresetParser.parse(pack.fileOf(path)) }.getOrNull() } }
    }

    fun applyLive() {
        val target = live ?: return
        coroutines.launch {
            val selections = choices.selections(scopes.first())
            val loaded = selections.takeIf { it.isNotEmpty() }?.let {
                withContext(Dispatchers.IO) { runCatching { ShaderLoader.load(pack, it) }.getOrNull() }
            }
            target.apply(loaded)
            error = null
            if (loaded != null) {
                delay(ERROR_CHECK_DELAY_MS)
                error = target.error()
            }
        }
    }

    fun choose(choice: ShaderChoice?) {
        choices.setChoice(scope, slot, choice)
        revision++
        applyLive()
    }

    fun setParameter(parameter: ShaderParameter, value: Float, default: Float) {
        choices.setParameter(scope, slot, parameter.name, if (abs(value - default) < parameter.step / 2f) null else value)
        revision++
        if (live != null && choices.resolve(scopes.first(), slot).owner == scope) {
            live.setParameter(parameter.name, value)
        }
    }

    val goBack: () -> Unit = {
        when {
            editingParameters -> editingParameters = false
            folder.isNotEmpty() -> folder = folder.substringBeforeLast('/', "")
            else -> onClose()
        }
    }
    BackHandler { goBack() }
    LaunchedEffect(scope, slot, editingParameters) {
        runCatching { firstFocus.requestFocus() }
    }
    LaunchedEffect(Unit) {
        if (live != null && choices.selections(scopes.first()).isNotEmpty()) {
            delay(ERROR_CHECK_DELAY_MS)
            error = live.error()
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(live != null) {
                if (live != null) detectTapGestures { goBack() }
            }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        val panelWidth = if (live != null) min(maxWidth, maxOf(maxWidth * 0.5f, 360.dp)) else maxWidth
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = if (live != null) 0.95f else 1f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(panelWidth)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                ScopeHeader(title = stringResource(R.string.shader_title), scope = scope, gameTitle = gameTitle, onBack = onClose)
                if (scopes.size > 1 && !editingParameters) {
                    ScopeTabs(scopes = scopes, selected = scope, onSelect = {
                        scope = it
                        folder = ""
                    })
                }
                if (!editingParameters) {
                    SlotTabs(selected = slot, onSelect = {
                        slot = it
                        folder = ""
                    })
                }
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    val parsed = preset
                    if (editingParameters && parsed != null) {
                        item(key = "params-title") {
                            ListRow(
                                glyph = "↺",
                                title = stringResource(R.string.shader_parameters_reset),
                                subtitle = parsed.name,
                                modifier = Modifier.focusRequester(firstFocus),
                            ) {
                                choices.resetParameters(scope, slot)
                                revision++
                                applyLive()
                            }
                        }
                        items(parsed.parameters, key = { "param-${it.name}" }) { parameter ->
                            val default = parsed.valueOf(parameter)
                            val current = values[parameter.name] ?: default
                            ParameterRow(parameter, current, changed = parameter.name in values) { value ->
                                setParameter(parameter, value, default)
                            }
                        }
                        return@LazyColumn
                    }
                    if (!installed) {
                        item(key = "pack") { PackCard() }
                    }
                    item(key = "auto") {
                        val subtitle = when (scope) {
                            SettingScope.Global -> stringResource(R.string.shader_auto_global)
                            else -> {
                                val owner = inherited.owner
                                val ownerName = if (owner != null) scopeLabel(owner) else stringResource(R.string.scope_global)
                                stringResource(R.string.shader_auto_inherit, ownerName, inherited.preset?.let(::presetName) ?: stringResource(R.string.shader_none))
                            }
                        }
                        OptionRow(
                            title = stringResource(R.string.shader_auto),
                            subtitle = subtitle,
                            selected = own == null,
                            modifier = Modifier.focusRequester(firstFocus),
                        ) { choose(null) }
                    }
                    if (scope != SettingScope.Global) {
                        item(key = "off") {
                            OptionRow(
                                title = stringResource(R.string.shader_off),
                                subtitle = stringResource(R.string.shader_off_hint),
                                selected = own == ShaderChoice.Off,
                            ) { choose(ShaderChoice.Off) }
                        }
                    }
                    if (ownPreset != null) {
                        item(key = "current") {
                            val count = preset?.parameters?.size ?: 0
                            OptionRow(
                                title = presetName(ownPreset),
                                subtitle = if (count > 0) stringResource(R.string.shader_parameters, count) else ownPreset,
                                selected = true,
                            ) { if (count > 0) editingParameters = true }
                        }
                    }
                    error?.let { message ->
                        item(key = "error") {
                            Text(
                                stringResource(R.string.shader_failed, message.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(160)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                    if (installed) {
                        item(key = "pick-title") {
                            SectionTitle(
                                if (folder.isEmpty()) stringResource(R.string.shader_pick) else "${stringResource(R.string.shader_pick)} · $folder",
                            )
                        }
                        if (folder.isNotEmpty()) {
                            item(key = "up") {
                                ListRow(glyph = "↑", title = stringResource(R.string.shader_up), subtitle = null) {
                                    folder = folder.substringBeforeLast('/', "")
                                }
                            }
                        } else if (featured.isNotEmpty()) {
                            item(key = "featured-title") { SectionTitle(stringResource(R.string.shader_featured)) }
                            items(featured, key = { "featured-${it.path}" }) { entry ->
                                ListRow(glyph = if (entry.path == ownPreset) "✓" else "◆", title = entry.name, subtitle = entry.path.substringBeforeLast('/')) {
                                    choose(ShaderChoice.Preset(entry.path))
                                }
                            }
                            item(key = "all-title") { SectionTitle(stringResource(R.string.shader_all)) }
                        }
                        items(entries, key = { "entry-${it.path}" }) { entry ->
                            if (entry.folder) {
                                ListRow(glyph = "▸", title = entry.name, subtitle = null) { folder = entry.path }
                            } else {
                                ListRow(glyph = if (entry.path == ownPreset) "✓" else "◇", title = entry.name, subtitle = null) {
                                    choose(ShaderChoice.Preset(entry.path))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val ERROR_CHECK_DELAY_MS = 800L

@Composable
private fun SlotTabs(selected: ShaderSlot, onSelect: (ShaderSlot) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        for (slot in ShaderSlot.entries) {
            val interaction = remember(slot) { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val active = slot == selected
            val colors = MaterialTheme.colorScheme
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .focusBorder(focused, corner = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) colors.secondaryContainer else colors.surfaceVariant.copy(alpha = 0.45f))
                    .pressable(interaction) { onSelect(slot) }
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    stringResource(slotLabel(slot)),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun slotLabel(slot: ShaderSlot): Int = when (slot) {
    ShaderSlot.Pre -> R.string.shader_slot_pre
    ShaderSlot.Main -> R.string.shader_slot_main
}

private fun presetName(path: String): String = path.substringAfterLast('/').substringBeforeLast('.')

@Composable
private fun PackCard() {
    val context = LocalContext.current
    val running = UpdateCenter.running?.takeIf { it.task == UpdateTask.ShaderPack }
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .focusBorder(focused, corner = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.primaryContainer)
            .pressable(interaction, enabled = !UpdateCenter.busy) { UpdateCenter.installShaderPack(context) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(stringResource(R.string.shader_pack_needed), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = colors.onPrimaryContainer)
        Text(stringResource(R.string.shader_pack_hint), style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer.copy(alpha = 0.8f))
        Spacer(modifier = Modifier.height(8.dp))
        val progress = running?.progress
        when {
            running == null -> Text(
                stringResource(R.string.shader_pack_download),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = colors.primary,
            )
            progress == null -> BusyBar(modifier = Modifier.fillMaxWidth())
            else -> LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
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
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun OptionRow(title: String, subtitle: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .focusBorder(focused, corner = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.45f))
            .pressable(interaction, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) colors.onPrimaryContainer else colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (selected) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ListRow(glyph: String, title: String, subtitle: String?, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .focusBorder(focused, corner = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.35f))
            .pressable(interaction, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(glyph, style = MaterialTheme.typography.bodyLarge, color = colors.primary, textAlign = TextAlign.Center, modifier = Modifier.width(24.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ParameterRow(parameter: ShaderParameter, value: Float, changed: Boolean, onChange: (Float) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    fun stepped(direction: Int): Float {
        val steps = ((value - parameter.min) / parameter.step).roundToInt() + direction
        return (parameter.min + steps * parameter.step).coerceIn(parameter.min, parameter.max)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .focusBorder(focused, corner = 12.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.35f))
            .onKeyEvent { event ->
                val direction = when (event.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> 0
                }
                if (direction != 0 && event.type == KeyEventType.KeyDown) {
                    onChange(stepped(direction))
                }
                direction != 0
            }
            .pressable(interaction) {}
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(parameter.description.ifBlank { parameter.name }, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                format(value, parameter.step),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (changed) FontWeight.Bold else FontWeight.Normal,
                color = if (changed) colors.primary else colors.onSurfaceVariant,
            )
        }
        StepButton("−", enabled = value > parameter.min) { onChange(stepped(-1)) }
        StepButton("+", enabled = value < parameter.max) { onChange(stepped(1)) }
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .padding(start = 6.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(if (enabled) colors.secondaryContainer else colors.onSurface.copy(alpha = 0.08f))
            .border(1.dp, colors.outline.copy(alpha = 0.2f), CircleShape)
            .focusProperties { canFocus = false }
            .clickable(enabled = enabled, interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSecondaryContainer else colors.onSurface.copy(alpha = 0.4f))
    }
}

private fun format(value: Float, step: Float): String {
    if (step >= 1f && abs(value - value.roundToInt()) < 0.0001f) {
        return value.roundToInt().toString()
    }
    val decimals = when {
        step >= 0.1f -> 2
        step >= 0.01f -> 2
        else -> 3
    }
    return "%.${decimals}f".format(value).trimEnd('0').trimEnd('.')
}
