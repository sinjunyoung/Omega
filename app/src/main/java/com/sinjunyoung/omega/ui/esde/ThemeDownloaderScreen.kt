package com.sinjunyoung.omega.ui.esde

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.ui.common.BusyBar
import com.sinjunyoung.omega.ui.common.BusyCircle
import com.sinjunyoung.omega.ui.common.pressable
import com.sinjunyoung.omega.ui.home.ConfirmDialog
import com.sinjunyoung.omega.ui.home.focusBorder
import com.sinjunyoung.omega.ui.theme.ThemeSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface ListPhase {
    data class Loading(val progress: Float?) : ListPhase
    data object Failed : ListPhase
    class Ready(val themes: List<ThemeListEntry>) : ListPhase
}

/** A download or update running: [name] is the theme's, null for the themes list; [progress] null until it starts. */
private class Busy(val name: String?, val progress: ThemeProgress? = null)

private sealed interface PendingConfirm {
    class Manual(val entry: ThemeListEntry, val folder: String) : PendingConfirm
    class Delete(val entry: ThemeListEntry) : PendingConfirm
}

/**
 * ES-DE's theme downloader (GuiThemeDownloader): the themes list on the left, the selected theme's first screenshot,
 * status, author and option counts on the right. A downloads the theme, or updates it; X shows its screenshots; Y deletes
 * it; B closes. A download can't be cut off, as there.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ThemeDownloaderScreen(themesRoot: File, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloader = remember(themesRoot) { ThemeDownloader(themesRoot) }
    var phase by remember { mutableStateOf<ListPhase>(ListPhase.Loading(null)) }
    var busy by remember { mutableStateOf<Busy?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableIntStateOf(0) }
    // Bumped after a download or delete, so the states are read again.
    var inventory by remember { mutableIntStateOf(0) }
    var confirm by remember { mutableStateOf<PendingConfirm?>(null) }
    var viewer by remember { mutableStateOf<ThemeListEntry?>(null) }
    val firstFocus = remember { FocusRequester() }

    val doneText = stringResource(R.string.theme_dl_done)
    val updatedText = stringResource(R.string.theme_dl_updated)
    val upToDateText = stringResource(R.string.theme_dl_up_to_date)
    val deletedText = stringResource(R.string.theme_dl_deleted)
    val failedFormat = stringResource(R.string.theme_dl_failed)
    val deleteFailedText = stringResource(R.string.theme_dl_delete_failed)
    val unsupportedText = stringResource(R.string.theme_dl_unsupported)

    BackHandler(enabled = busy == null && viewer == null && confirm == null, onBack = onClose)
    BackHandler(enabled = busy != null) { }

    // GuiThemeDownloader::updateThemesList on every open: only a newer list is downloaded.
    LaunchedEffect(downloader) {
        busy = Busy(null)
        val updated = runCatching { downloader.updateList { progress -> busy = Busy(null, progress); phase = ListPhase.Loading(progress.fraction) } }
        busy = null
        if (updated.isFailure && !downloader.hasList) {
            phase = ListPhase.Failed
            return@LaunchedEffect
        }
        if (updated.isFailure) {
            message = failedFormat.format(updated.exceptionOrNull()?.message.orEmpty())
        }
        phase = runCatching { withContext(Dispatchers.IO) { ListPhase.Ready(downloader.readList()) } }.getOrElse { ListPhase.Failed }
    }

    val themes = (phase as? ListPhase.Ready)?.themes.orEmpty()
    // Each theme's folder is looked at (and its install file read) on /Omega: off the main thread, the last states shown
    // meanwhile.
    val states by produceState(emptyList<ThemeState>(), themes, inventory) {
        value = withContext(Dispatchers.IO) { themes.map { downloader.state(it) } }
    }
    LaunchedEffect(themes.isNotEmpty()) {
        if (themes.isNotEmpty()) {
            runCatching { firstFocus.requestFocus() }
        }
    }

    fun download(entry: ThemeListEntry) {
        if (busy != null) {
            return
        }
        if (entry.source == null) {
            message = unsupportedText
            return
        }
        scope.launch {
            busy = Busy(entry.name)
            message = null
            val result = runCatching { downloader.install(entry) { progress -> busy = Busy(entry.name, progress) } }
            busy = null
            inventory++
            message = result.fold(
                onSuccess = {
                    when (it) {
                        ThemeInstallResult.DOWNLOADED -> doneText
                        ThemeInstallResult.UPDATED -> updatedText
                        ThemeInstallResult.UP_TO_DATE -> upToDateText
                    }
                },
                onFailure = { failedFormat.format(it.message.orEmpty()) },
            )
            if (result.getOrNull().let { it == ThemeInstallResult.DOWNLOADED || it == ThemeInstallResult.UPDATED } && entry.reponame == ThemeSettings.esde) {
                ThemeSettings.themesChanged()
            }
        }
    }

    fun select(index: Int) {
        val entry = themes.getOrNull(index) ?: return
        // Not yet known whether the folder was put there by hand, which asks first.
        if (states.size != themes.size) {
            return
        }
        when (val state = states.getOrNull(index)) {
            is ThemeState.Manual -> confirm = PendingConfirm.Manual(entry, state.folder)
            else -> download(entry)
        }
    }

    fun askDelete(index: Int) {
        val entry = themes.getOrNull(index) ?: return
        if (busy == null && states.getOrNull(index) is ThemeState.Installed) {
            confirm = PendingConfirm.Delete(entry)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.nativeKeyEvent.repeatCount != 0) {
                    return@onKeyEvent false
                }
                when (event.key) {
                    Key.ButtonX -> {
                        themes.getOrNull(selected)?.takeIf { it.screenshots.isNotEmpty() }?.let { viewer = it }
                        true
                    }
                    Key.ButtonY -> {
                        askDelete(selected)
                        true
                    }
                    else -> false
                }
            },
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            Text(
                stringResource(R.string.theme_dl_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 4.dp),
            )
            val running = busy
            if (running != null) {
                Text(busyText(running), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp))
                val fraction = running.progress?.fraction
                val barModifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = barModifier)
                } else {
                    // Frame-clock bar: Material's indeterminate one stands still with the animator duration scale off.
                    BusyBar(barModifier)
                }
            }
            message?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (val current = phase) {
                    is ListPhase.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { BusyCircle() }
                    ListPhase.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.theme_dl_list_failed), textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
                    }
                    is ListPhase.Ready -> BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val wide = maxWidth > maxHeight
                        val entry = current.themes.getOrNull(selected)
                        val state = states.getOrNull(selected)
                        val list: @Composable (Modifier) -> Unit = { modifier ->
                            ThemeList(current.themes, states, selected, firstFocus, onFocus = { selected = it }, onSelect = ::select, modifier = modifier)
                        }
                        val info: @Composable (Modifier) -> Unit = { modifier ->
                            if (entry != null && state != null) {
                                ThemeInfo(
                                    downloader = downloader,
                                    entry = entry,
                                    state = state,
                                    enabled = busy == null,
                                    onDownload = { select(selected) },
                                    onScreenshots = { viewer = entry },
                                    onDelete = { askDelete(selected) },
                                    modifier = modifier,
                                )
                            }
                        }
                        if (wide) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                list(Modifier.weight(0.42f).fillMaxSize())
                                info(Modifier.weight(0.58f).fillMaxSize())
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                info(Modifier.fillMaxWidth())
                                list(Modifier.weight(1f).fillMaxWidth())
                            }
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.theme_dl_help),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
    }

    when (val pending = confirm) {
        is PendingConfirm.Manual -> ConfirmDialog(
            title = stringResource(R.string.theme_dl_manual_title),
            message = stringResource(R.string.theme_dl_manual_message, pending.folder),
            onConfirm = { download(pending.entry) },
            onDismiss = { confirm = null },
        )
        is PendingConfirm.Delete -> ConfirmDialog(
            title = stringResource(R.string.theme_dl_delete_title),
            message = stringResource(R.string.theme_dl_delete_message, pending.entry.name),
            onConfirm = {
                val entry = pending.entry
                scope.launch {
                    val deleted = withContext(Dispatchers.IO) { downloader.delete(entry) }
                    inventory++
                    message = if (deleted) deletedText else deleteFailedText
                    if (deleted && entry.reponame == ThemeSettings.esde) {
                        ThemeSettings.themesChanged()
                    }
                }
            },
            onDismiss = { confirm = null },
        )
        null -> Unit
    }

    viewer?.let { entry -> ScreenshotViewer(downloader, entry, onClose = { viewer = null }) }
}

@Composable
private fun ThemeList(
    themes: List<ThemeListEntry>,
    states: List<ThemeState>,
    selected: Int,
    firstFocus: FocusRequester,
    onFocus: (Int) -> Unit,
    onSelect: (Int) -> Unit,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        itemsIndexed(themes, key = { _, entry -> entry.reponame }) { index, entry ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val colors = MaterialTheme.colorScheme
            val state = states.getOrNull(index)
            val mark = when {
                state is ThemeState.Installed -> " ✓"
                state is ThemeState.Manual -> " ⊘"
                entry.newEntry -> " ★"
                else -> ""
            }
            Text(
                entry.name.uppercase() + mark,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (index == selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .let { if (index == 0) it.focusRequester(firstFocus) else it }
                    .onFocusChanged { if (it.isFocused) onFocus(index) }
                    .focusBorder(focused, corner = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (index == selected) colors.surfaceVariant.copy(alpha = 0.6f) else Color.Transparent)
                    // A tap first selects (as the D-pad does); A or a tap on the selected one downloads it.
                    .pressable(interaction) { if (index == selected) onSelect(index) else onFocus(index) }
                    .alpha(if (entry.deprecated) 0.4f else 1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun ThemeInfo(
    downloader: ThemeDownloader,
    entry: ThemeListEntry,
    state: ThemeState,
    enabled: Boolean,
    onDownload: () -> Unit,
    onScreenshots: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val shot = entry.screenshots.firstOrNull()?.let(downloader::screenshotFile)
        val bitmap = rememberScreenshot(shot, 1280)
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                // updateInfoPane: a deprecated theme's screenshot is grey and darker.
                val filter = if (entry.deprecated) ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) else null
                Image(bitmap, contentDescription = null, contentScale = ContentScale.Fit, colorFilter = filter, modifier = Modifier.fillMaxSize().alpha(if (entry.deprecated) 0.8f else 1f))
            }
        }
        val status = when (state) {
            is ThemeState.Installed -> stringResource(R.string.theme_dl_installed)
            is ThemeState.Manual -> stringResource(R.string.theme_dl_manual)
            ThemeState.NotInstalled -> stringResource(if (entry.newEntry) R.string.theme_dl_not_installed_new else R.string.theme_dl_not_installed)
        }
        Text(
            status,
            style = MaterialTheme.typography.labelLarge,
            color = when (state) {
                is ThemeState.Installed -> Color(0xFF5BC236)
                is ThemeState.Manual -> colors.error
                ThemeState.NotInstalled -> colors.onSurfaceVariant
            },
        )
        Text(
            stringResource(R.string.theme_dl_counts, entry.variants.size, entry.colorSchemes.size, entry.aspectRatios.size, entry.fontSizes.size),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Text(
            if (entry.deprecated) stringResource(R.string.theme_dl_deprecated) else stringResource(R.string.theme_dl_author, entry.author),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InfoButton(stringResource(if (state is ThemeState.Installed) R.string.theme_dl_update else R.string.theme_dl_install), enabled, onDownload)
            if (entry.screenshots.isNotEmpty()) {
                InfoButton(stringResource(R.string.theme_dl_screenshots), true, onScreenshots)
            }
            if (state is ThemeState.Installed) {
                InfoButton(stringResource(R.string.theme_dl_delete), enabled, onDelete)
            }
        }
    }
}

@Composable
private fun InfoButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .widthIn(min = 72.dp)
            .focusBorder(focused, corner = 20.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.12f))
            .pressable(interaction, enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (enabled) colors.onPrimary else colors.onSurface.copy(alpha = 0.45f))
    }
}

/** setupFullscreenViewer: the theme's screenshots one at a time with their captions; left and right step through them. */
@Composable
private fun ScreenshotViewer(downloader: ThemeDownloader, entry: ThemeListEntry, onClose: () -> Unit) {
    var index by remember(entry) { mutableIntStateOf(0) }
    val count = entry.screenshots.size
    val focus = remember { FocusRequester() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val shot = entry.screenshots.getOrNull(index)
        val bitmap = rememberScreenshot(shot?.let(downloader::screenshotFile), 1920)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(focus)
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) {
                        return@onKeyEvent false
                    }
                    when (event.key) {
                        Key.DirectionLeft, Key.ButtonL1 -> {
                            index = (index - 1 + count) % count
                            true
                        }
                        Key.DirectionRight, Key.ButtonR1 -> {
                            index = (index + 1) % count
                            true
                        }
                        Key.ButtonA, Key.ButtonB, Key.ButtonX, Key.Escape, Key.Enter -> {
                            onClose()
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                // A tap steps to the next screenshot.
                .pointerInput(count) { detectTapGestures(onTap = { index = (index + 1) % count }) },
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(bitmap, contentDescription = shot?.caption, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            }
            Text(
                "${shot?.caption.orEmpty()}  ${index + 1}/$count",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** A screenshot decoded at most [maxWidth] wide, off the main thread. */
@Composable
private fun rememberScreenshot(file: File?, maxWidth: Int): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(null, file, maxWidth) {
        value = null
        val path = file?.path ?: return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= maxWidth) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bitmap
}

/**
 * "Theme (1/2) downloading 45% · 12.3 / 27.0 MB": the step, and how far it is — only the megabytes received when the
 * server gave no size, and the files written when unpacking.
 */
@Composable
private fun busyText(busy: Busy): String {
    val progress = busy.progress
    val step = progress?.step ?: ThemeStep.DOWNLOAD
    val what = when (step) {
        ThemeStep.DOWNLOAD -> busy.name?.let { stringResource(R.string.theme_dl_downloading, it) } ?: stringResource(R.string.theme_dl_loading_list)
        ThemeStep.EXTRACT -> busy.name?.let { stringResource(R.string.theme_dl_extracting, it) } ?: stringResource(R.string.theme_dl_extracting_list)
    }
    val label = stringResource(R.string.theme_dl_step, step.ordinal + 1, ThemeStep.entries.size, what)
    if (progress == null) {
        return label
    }
    val percent = progress.fraction?.let { " ${(it * 100).toInt()}%" }.orEmpty()
    val detail = when {
        step == ThemeStep.EXTRACT && progress.fileCount > 0 ->
            stringResource(R.string.theme_dl_files, progress.files, progress.fileCount)
        progress.total > 0 -> stringResource(R.string.theme_dl_size_of, megabytes(progress.done), megabytes(progress.total))
        progress.done > 0 -> stringResource(R.string.theme_dl_size, megabytes(progress.done))
        else -> null
    }
    return label + percent + detail?.let { " · $it" }.orEmpty()
}

private fun megabytes(bytes: Long): String = String.format(java.util.Locale.ROOT, "%.1f", bytes / 1_048_576.0)
