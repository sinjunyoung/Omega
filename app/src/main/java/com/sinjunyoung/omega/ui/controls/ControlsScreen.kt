package com.sinjunyoung.omega.ui.controls

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.input.ControlOrigin
import com.sinjunyoung.omega.input.ControlProfiles
import com.sinjunyoung.omega.input.ControlScope
import com.sinjunyoung.omega.input.InputCapture
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.input.ResolvedControl
import com.sinjunyoung.omega.ui.home.ConfirmDialog
import com.sinjunyoung.omega.ui.home.focusBorder
import kotlin.math.ceil

private const val CAPTURE_SECONDS = 5

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ControlsScreen(scopes: List<ControlScope>, gameTitle: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val profiles = remember { ControlProfiles(context) }
    var scope by remember { mutableStateOf(scopes.first()) }
    var revision by remember { mutableIntStateOf(0) }
    val resolved = remember(scope, revision) { profiles.resolve(scope) }
    val overrides = remember(scope, revision) { profiles.overrides(scope) }
    val groups = remember(scope) { ControlLayouts.groupsFor(scope.system) }
    var capturing by remember { mutableStateOf<ControlItem?>(null) }
    var lastControl by remember { mutableStateOf<InputControl?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val autoFocus = remember { FocusRequester() }
    val rowFocus = remember { mutableMapOf<InputControl, FocusRequester>() }

    fun stopCapture() {
        InputCapture.stop()
        capturing = null
    }

    BackHandler {
        if (capturing != null) stopCapture() else onClose()
    }
    DisposableEffect(Unit) {
        onDispose { InputCapture.stop() }
    }
    LaunchedEffect(scope) {
        runCatching { autoFocus.requestFocus() }
    }
    LaunchedEffect(capturing) {
        val item = capturing
        if (item == null) {
            lastControl?.let { control -> runCatching { rowFocus[control]?.requestFocus() } }
            return@LaunchedEffect
        }
        InputCapture.start { input ->
            profiles.bind(scope, item.control, input)
            revision++
            capturing = null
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
            Header(scope = scope, gameTitle = gameTitle, onBack = onClose)
            if (scopes.size > 1) {
                ScopeTabs(scopes = scopes, selected = scope, onSelect = { scope = it })
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 300.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    AutoCard(
                        scope = scope,
                        customCount = overrides.size,
                        modifier = Modifier.focusRequester(autoFocus),
                        onClick = { if (overrides.isNotEmpty()) confirmReset = true },
                    )
                }
                for (group in groups) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(group.title),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp),
                        )
                    }
                    items(group.items, key = { it.control.name }) { item ->
                        val focus = rowFocus.getOrPut(item.control) { FocusRequester() }
                        ControlRow(
                            item = item,
                            resolved = resolved.getValue(item.control),
                            own = item.control in overrides,
                            modifier = Modifier.focusRequester(focus),
                            onClick = {
                                lastControl = item.control
                                capturing = item
                            },
                            onClear = {
                                profiles.clear(scope, item.control)
                                revision++
                            },
                        )
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        stringResource(R.string.controls_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 16.dp),
                    )
                }
            }
        }
    }

    capturing?.let { item ->
        CaptureOverlay(
            item = item,
            onUnbind = {
                profiles.bind(scope, item.control, null)
                revision++
                stopCapture()
            },
            onCancel = ::stopCapture,
        )
    }

    if (confirmReset) {
        ConfirmDialog(
            title = stringResource(R.string.controls_reset_title),
            message = stringResource(R.string.controls_reset_message, overrides.size),
            onConfirm = {
                profiles.reset(scope)
                revision++
            },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun Header(scope: ControlScope, gameTitle: String?, onBack: () -> Unit) {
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
                .pressable(interaction, onBack),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.controls_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                scopeDescription(scope, gameTitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ScopeTabs(scopes: List<ControlScope>, selected: ControlScope, onSelect: (ControlScope) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        for (scope in scopes) {
            val interaction = remember(scope) { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val active = scope == selected
            val colors = MaterialTheme.colorScheme
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(40.dp)
                    .focusBorder(focused, corner = 20.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) colors.primary else colors.surfaceVariant)
                    .pressable(interaction) { onSelect(scope) }
                    .padding(horizontal = 18.dp),
            ) {
                Text(
                    scopeLabel(scope),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AutoCard(scope: ControlScope, customCount: Int, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val automatic = customCount == 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .focusBorder(focused, corner = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (automatic) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.6f))
            .pressable(interaction, onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        RadioButton(selected = automatic, onClick = null)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(R.string.controls_auto),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (automatic) colors.onPrimaryContainer else colors.onSurface,
            )
            Text(
                stringResource(
                    when (scope) {
                        ControlScope.Global -> R.string.controls_auto_global
                        is ControlScope.Platform -> R.string.controls_auto_platform
                        is ControlScope.Game -> R.string.controls_auto_game
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (automatic) colors.onPrimaryContainer.copy(alpha = 0.8f) else colors.onSurfaceVariant,
            )
        }
        if (!automatic) {
            Text(
                stringResource(R.string.controls_custom_count, customCount),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun ControlRow(
    item: ControlItem,
    resolved: ResolvedControl,
    own: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onClear: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val label = inputsLabel(resolved.inputs)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .weight(1f)
                .height(60.dp)
                .focusBorder(focused, corner = 14.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceVariant.copy(alpha = if (own) 0.9f else 0.45f))
                .then(if (own) Modifier.border(1.5.dp, colors.primary.copy(alpha = 0.6f), RoundedCornerShape(14.dp)) else Modifier)
                .pressable(interaction, onClick)
                .padding(horizontal = 10.dp),
        ) {
            Badge(item.badge, size = 40)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                item.caption?.let {
                    Text(stringResource(it), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
                Text(
                    label ?: stringResource(R.string.controls_unbound),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (own) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (label == null) colors.onSurfaceVariant.copy(alpha = 0.6f) else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OriginTag(resolved.origin, own)
        }
        if (own) {
            val clearInteraction = remember { MutableInteractionSource() }
            val clearFocused by clearInteraction.collectIsFocusedAsState()
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 4.dp)
                    .size(44.dp)
                    .focusBorder(clearFocused, corner = 22.dp)
                    .clip(CircleShape)
                    .pressable(clearInteraction, onClear),
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.controls_clear), tint = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OriginTag(origin: ControlOrigin, own: Boolean) {
    val colors = MaterialTheme.colorScheme
    val text = if (own) stringResource(R.string.controls_origin_own) else originLabel(origin)
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (own) colors.onPrimary else colors.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (own) colors.primary else colors.onSurface.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Badge(text: String, size: Int) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(colors.secondaryContainer),
    ) {
        Text(
            text,
            fontSize = (if (text.length > 2) size * 0.26f else size * 0.42f).sp,
            fontWeight = FontWeight.Bold,
            color = colors.onSecondaryContainer,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun CaptureOverlay(item: ControlItem, onUnbind: () -> Unit, onCancel: () -> Unit) {
    val progress = remember(item) { Animatable(1f) }
    LaunchedEffect(item) {
        progress.animateTo(0f, tween(CAPTURE_SECONDS * 1000, easing = LinearEasing))
        onCancel()
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .safeDrawingPadding(),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(24.dp).widthIn(max = 420.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
            ) {
                Badge(item.badge, size = 64)
                item.caption?.let {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(stringResource(it), style = MaterialTheme.typography.labelLarge)
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(stringResource(R.string.controls_capture_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.controls_capture_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(16.dp))
                LinearProgressIndicator(progress = { progress.value }, modifier = Modifier.fillMaxWidth())
                Text(
                    stringResource(R.string.controls_capture_timeout, ceil(progress.value * CAPTURE_SECONDS).toInt()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onUnbind) { Text(stringResource(R.string.controls_unbind)) }
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
                }
            }
        }
    }
}

@Composable
private fun scopeLabel(scope: ControlScope): String = when (scope) {
    ControlScope.Global -> stringResource(R.string.controls_scope_global)
    is ControlScope.Platform -> stringResource(R.string.controls_scope_platform, stringResource(scope.system.shortNameRes))
    is ControlScope.Game -> stringResource(R.string.controls_scope_game)
}

@Composable
private fun scopeDescription(scope: ControlScope, gameTitle: String?): String = when (scope) {
    ControlScope.Global -> stringResource(R.string.controls_applies_global)
    is ControlScope.Platform -> stringResource(R.string.controls_applies_platform, stringResource(scope.system.shortNameRes))
    is ControlScope.Game -> stringResource(R.string.controls_applies_game, gameTitle.orEmpty())
}

@Composable
private fun originLabel(origin: ControlOrigin): String = stringResource(
    when (origin) {
        ControlOrigin.Auto -> R.string.controls_origin_auto
        ControlOrigin.Global -> R.string.controls_origin_global
        ControlOrigin.Platform -> R.string.controls_origin_platform
        ControlOrigin.Game -> R.string.controls_origin_game
    },
)

private fun Modifier.pressable(interaction: MutableInteractionSource, onClick: () -> Unit): Modifier =
    onKeyEvent { event ->
        val confirm = event.key == Key.ButtonA || event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (confirm && event.type == KeyEventType.KeyUp) {
            onClick()
        }
        confirm
    }
        .focusable(interactionSource = interaction)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
