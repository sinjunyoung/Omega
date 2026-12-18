package com.sinjunyoung.omega.ui.game

import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode
import com.sinjunyoung.omega.game.StateSlot
import com.sinjunyoung.omega.ui.common.MenuSwitch
import com.sinjunyoung.omega.ui.common.SidePanel
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingValue
import com.sinjunyoung.omega.coresetting.SettingGroup
import com.sinjunyoung.omega.ui.video.coreSettingValueLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

enum class MenuPage {
    Main,
    Save,
    Load,
    Speed,
    Filter,
    Disc,
    Layout,
    Fit,
    Graphics,
    Renderer,
    Display,
    CoreOption,
    Sound,
    SoundOption,
    System,
    SystemOption,
    ;

    val parent: MenuPage
        get() = when (this) {
            Filter, Graphics, Renderer, Layout, Fit, CoreOption -> Display
            SoundOption -> Sound
            SystemOption -> System
            else -> Main
        }

    val docked: Boolean
        get() = this != Save && this != Load
}

class GameMenuActions(
    val onResume: () -> Unit,
    val onSave: suspend (StateSlot) -> Boolean,
    val onLoad: suspend (StateSlot) -> Boolean,
    val onSpeed: (FastForwardSpeed) -> Unit,
    val onFilter: (VideoFilter) -> Unit,
    val onDisc: suspend (Int) -> Boolean,
    val onLayout: (DsLayout) -> Unit,
    val onFit: (ScreenFit) -> Unit,
    val onGraphics: (GraphicsMode) -> Unit,
    val onRenderer: (RendererMode) -> Unit,
    val onDualScreen: () -> Unit,
    val onShowFps: () -> Unit,
    val onScreenshot: suspend () -> Boolean,
    val onThumbnail: suspend () -> Boolean,
    val onReset: () -> Unit,
    val onKeyboard: (() -> Unit)?,
    val onControls: () -> Unit,
    val onShaders: () -> Unit,
    val onGpuDriver: () -> Unit,
    val onCoreSetting: (CoreSetting, String) -> Unit,
    val onExit: () -> Unit,
    val slots: () -> List<StateSlot>,
    val onMessage: (String) -> Unit,
)

@Composable
fun GameMenu(
    title: String,
    speed: FastForwardSpeed,
    filter: VideoFilter,
    discs: DiscState?,
    layout: DsLayout?,
    fit: ScreenFit?,
    graphics: GraphicsMode?,
    graphicsChoices: List<GraphicsMode>,
    graphicsLabel: (GraphicsMode) -> String,
    renderer: RendererMode?,
    rendererChoices: List<RendererMode>,
    dualScreen: Boolean?,
    showFps: Boolean,
    shaderName: String?,
    coreSettings: List<CoreSettingValue>,
    states: Boolean,
    page: MenuPage,
    onPage: (MenuPage) -> Unit,
    actions: GameMenuActions,
) {
    val scope = rememberCoroutineScope()
    val discChanged = stringResource(R.string.game_disc_changed)
    val discFailed = stringResource(R.string.game_disc_failed)
    val discNumber = stringResource(R.string.game_disc_number)
    var editing by remember { mutableStateOf<CoreSetting?>(null) }
    val back: () -> Unit = { if (page == MenuPage.Main) actions.onResume() else onPage(page.parent) }
    BackHandler { back() }

    val body: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (page != MenuPage.Main) {
                Text(
                    text = "‹ " + stringResource(R.string.common_back),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onPage(page.parent) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = when (page) {
                    MenuPage.Main -> title
                    MenuPage.Save -> stringResource(R.string.game_menu_save_state)
                    MenuPage.Load -> stringResource(R.string.game_menu_load_state)
                    MenuPage.Speed -> stringResource(R.string.game_menu_fast_forward)
                    MenuPage.Filter -> stringResource(R.string.game_menu_filter)
                    MenuPage.Disc -> stringResource(R.string.game_menu_disc)
                    MenuPage.Layout, MenuPage.Fit -> stringResource(R.string.game_menu_layout)
                    MenuPage.Graphics -> stringResource(R.string.game_menu_scale)
                    MenuPage.Renderer -> stringResource(R.string.game_menu_renderer)
                    MenuPage.Display -> stringResource(R.string.game_menu_graphics)
                    MenuPage.CoreOption, MenuPage.SoundOption, MenuPage.SystemOption -> editing?.let { stringResource(it.titleRes) }.orEmpty()
                    MenuPage.Sound -> stringResource(R.string.game_menu_sound)
                    MenuPage.System -> stringResource(R.string.game_menu_system)
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        when (page) {
            MenuPage.Main -> MainPage(speed, filter, discs, shaderName, coreSettings.map { it.setting.group }.toSet(), states, actions, onPage)
            MenuPage.Display -> DisplayPage(filter, layout, fit, graphics, graphicsLabel, renderer, dualScreen, showFps, shaderName, coreSettings, actions, onPage) {
                editing = it
                onPage(MenuPage.CoreOption)
            }
            MenuPage.Sound -> GroupPage(coreSettings, SettingGroup.Sound, "♪") {
                editing = it
                onPage(MenuPage.SoundOption)
            }
            MenuPage.System -> GroupPage(coreSettings, SettingGroup.System, "☰") {
                editing = it
                onPage(MenuPage.SystemOption)
            }
            MenuPage.CoreOption, MenuPage.SoundOption, MenuPage.SystemOption -> coreSettings.firstOrNull { it.setting == editing }?.let { item ->
                ChoicePage(
                    options = item.choices.map { it.value },
                    selected = item.value,
                    label = { coreSettingValueLabel(item.choices, it) },
                ) {
                    actions.onCoreSetting(item.setting, it)
                    onPage(page.parent)
                }
            }
            MenuPage.Save -> SlotPage(saving = true, actions = actions) { onPage(MenuPage.Main) }
            MenuPage.Load -> SlotPage(saving = false, actions = actions) { onPage(MenuPage.Main) }
            MenuPage.Speed -> ChoicePage(
                options = FastForwardSpeed.entries,
                selected = speed,
                label = { speedLabel(it) },
            ) {
                actions.onSpeed(it)
                actions.onResume()
            }
            MenuPage.Filter -> ChoicePage(
                options = VideoFilter.entries,
                selected = filter,
                label = { filterLabel(it) },
            ) {
                actions.onFilter(it)
                onPage(MenuPage.Display)
            }
            MenuPage.Graphics -> if (graphics != null) {
                ChoicePage(
                    options = graphicsChoices,
                    selected = graphics,
                    label = { graphicsLabel(it) },
                ) {
                    actions.onGraphics(it)
                    onPage(MenuPage.Display)
                }
            }
            MenuPage.Renderer -> if (renderer != null) {
                ChoicePage(
                    options = rendererChoices,
                    selected = renderer,
                    label = { stringResource(it.labelRes) },
                ) {
                    actions.onRenderer(it)
                    onPage(MenuPage.Display)
                }
            }
            MenuPage.Layout -> if (layout != null) {
                ChoicePage(
                    options = DsLayout.entries,
                    selected = layout,
                    label = { stringResource(it.labelRes) },
                ) {
                    actions.onLayout(it)
                    if (it != DsLayout.Custom) {
                        actions.onResume()
                    }
                }
            }
            MenuPage.Fit -> if (fit != null) {
                ChoicePage(
                    options = ScreenFit.entries,
                    selected = fit,
                    label = { stringResource(it.labelRes) },
                ) {
                    actions.onFit(it)
                    if (it != ScreenFit.Custom) {
                        actions.onResume()
                    }
                }
            }
            MenuPage.Disc -> if (discs != null) {
                ChoicePage(
                    options = (0 until discs.count).toList(),
                    selected = discs.current,
                    label = { discLabel(discs, it) },
                ) { index ->
                    scope.launch {
                        val label = discs.labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: discNumber.format(index + 1, discs.count)
                        actions.onMessage(if (actions.onDisc(index)) discChanged.format(label) else discFailed)
                        actions.onResume()
                    }
                }
            }
        }
    }

    if (page.docked) {
        SidePanel(docked = true, onOutside = back) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { body() }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { back() }
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(16.dp)
                    .widthIn(max = 600.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) { body() }
            }
        }
    }
}

@Composable
private fun MainPage(
    speed: FastForwardSpeed,
    filter: VideoFilter,
    discs: DiscState?,
    shaderName: String?,
    groups: Set<SettingGroup>,
    states: Boolean,
    actions: GameMenuActions,
    onPage: (MenuPage) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val screenshotSaved = stringResource(R.string.game_screenshot_saved)
    val screenshotFailed = stringResource(R.string.game_screenshot_failed)
    val thumbnailSaved = stringResource(R.string.game_thumbnail_saved)
    val thumbnailFailed = stringResource(R.string.game_thumbnail_failed)
    val items = listOfNotNull(
        MenuItem("▶", stringResource(R.string.game_menu_resume), null) { actions.onResume() },
        if (states) MenuItem("⤓", stringResource(R.string.game_menu_save_state), null) { onPage(MenuPage.Save) } else null,
        if (states) MenuItem("⤒", stringResource(R.string.game_menu_load_state), null) { onPage(MenuPage.Load) } else null,
        MenuItem("»", stringResource(R.string.game_menu_fast_forward), speedLabel(speed)) { onPage(MenuPage.Speed) },
        discs?.let { MenuItem("◉", stringResource(R.string.game_menu_disc), stringResource(R.string.game_disc_number, it.current + 1, it.count)) { onPage(MenuPage.Disc) } },
        MenuItem("⌨", stringResource(R.string.game_menu_controls), null) { actions.onControls() },
        actions.onKeyboard?.let { MenuItem("Aa", stringResource(R.string.game_menu_keyboard), null) { it() } },
        MenuItem("▣", stringResource(R.string.game_menu_graphics), null) { onPage(MenuPage.Display) },
        if (SettingGroup.Sound in groups) MenuItem("♪", stringResource(R.string.game_menu_sound), null) { onPage(MenuPage.Sound) } else null,
        if (SettingGroup.System in groups) MenuItem("☰", stringResource(R.string.game_menu_system), null) { onPage(MenuPage.System) } else null,
        MenuItem("◎", stringResource(R.string.game_menu_screenshot), null) {
            scope.launch {
                actions.onMessage(if (actions.onScreenshot()) screenshotSaved else screenshotFailed)
            }
        },
        MenuItem("▤", stringResource(R.string.game_menu_thumbnail), null) {
            scope.launch {
                actions.onMessage(if (actions.onThumbnail()) thumbnailSaved else thumbnailFailed)
            }
        },
        MenuItem("↺", stringResource(R.string.game_menu_reset), null) {
            actions.onReset()
            actions.onResume()
        },
        MenuItem("✕", stringResource(R.string.game_menu_exit), null) { actions.onExit() },
    )
    MenuGrid(items)
}

@Composable
private fun DisplayPage(
    filter: VideoFilter,
    layout: DsLayout?,
    fit: ScreenFit?,
    graphics: GraphicsMode?,
    graphicsLabel: (GraphicsMode) -> String,
    renderer: RendererMode?,
    dualScreen: Boolean?,
    showFps: Boolean,
    shaderName: String?,
    coreSettings: List<CoreSettingValue>,
    actions: GameMenuActions,
    onPage: (MenuPage) -> Unit,
    onCoreSetting: (CoreSetting) -> Unit,
) {
    val extra = coreSettings.filter { it.setting.group == SettingGroup.Graphics }.map { item ->
        MenuItem("◑", stringResource(item.setting.titleRes), coreSettingValueLabel(item.choices, item.value)) { onCoreSetting(item.setting) }
    }
    val items = listOfNotNull(
        graphics?.let { MenuItem("◇", stringResource(R.string.game_menu_scale), graphicsLabel(it)) { onPage(MenuPage.Graphics) } },
        renderer?.let { MenuItem("▣", stringResource(R.string.game_menu_renderer), stringResource(it.labelRes)) { onPage(MenuPage.Renderer) } },
        MenuItem("◐", stringResource(R.string.game_menu_filter), filterLabel(filter)) { onPage(MenuPage.Filter) },
        MenuItem("✦", stringResource(R.string.game_menu_shader), shaderName ?: stringResource(R.string.shader_none)) { actions.onShaders() },
        renderer?.let { MenuItem("⚙", stringResource(R.string.gpu_title), null) { actions.onGpuDriver() } },
        layout?.let { MenuItem("▤", stringResource(R.string.game_menu_layout), stringResource(it.labelRes)) { onPage(MenuPage.Layout) } },
        fit?.let { MenuItem("▤", stringResource(R.string.game_menu_layout), stringResource(it.labelRes)) { onPage(MenuPage.Fit) } },
        dualScreen?.let {
            MenuItem("⧉", stringResource(R.string.game_menu_dual_screen), null, toggle = it) {
                actions.onDualScreen()
            }
        },
    ) + extra + MenuItem("#", stringResource(R.string.game_menu_show_fps), null, toggle = showFps) {
        actions.onShowFps()
    }
    MenuGrid(items)
}

@Composable
private fun GroupPage(coreSettings: List<CoreSettingValue>, group: SettingGroup, icon: String, onCoreSetting: (CoreSetting) -> Unit) {
    val items = coreSettings.filter { it.setting.group == group }.map { item ->
        MenuItem(icon, stringResource(item.setting.titleRes), coreSettingValueLabel(item.choices, item.value)) { onCoreSetting(item.setting) }
    }
    MenuGrid(items)
}

@Composable
private fun MenuGrid(items: List<MenuItem>) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (maxWidth < 440.dp) 1 else 2),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(items) { index, item ->
                MenuRow(item, if (index == 0) Modifier.focusRequester(focus) else Modifier)
            }
        }
    }
}

@Composable
private fun menuBackground(focused: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    return if (focused) colors.onSurface.copy(alpha = 0.16f) else colors.onSurface.copy(alpha = 0.05f)
}

@Composable
private fun menuBorder(focused: Boolean): Color =
    if (focused) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f) else Color.Transparent

private class MenuItem(val glyph: String, val label: String, val detail: String?, val toggle: Boolean? = null, val onClick: () -> Unit)

@Composable
private fun MenuRow(item: MenuItem, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(menuBackground(focused))
            .border(1.5.dp, menuBorder(focused), RoundedCornerShape(10.dp))
            .menuClickable(interaction, item.onClick)
            .padding(horizontal = 12.dp),
    ) {
        Text(
            item.glyph,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            color = colors.onSurface.copy(alpha = 0.8f),
            modifier = Modifier.widthIn(min = 22.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            item.label,
            fontSize = 14.sp,
            maxLines = 1,
            color = colors.onSurface,
        )
        Spacer(modifier = Modifier.width(8.dp).weight(1f))
        item.detail?.let {
            Text(
                it,
                fontSize = 12.sp,
                color = colors.onSurface.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
        item.toggle?.let { MenuSwitch(it) }
    }
}

@Composable
private fun SlotPage(saving: Boolean, actions: GameMenuActions, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val slots = remember(revision) { actions.slots().filter { saving.not() || !it.isAuto } }
    val savedText = stringResource(R.string.game_state_saved)
    val loadedText = stringResource(R.string.game_state_loaded)
    val failedText = stringResource(R.string.game_state_failed)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 2.dp),
    ) {
        itemsIndexed(slots, key = { _, slot -> slot.index }) { index, slot ->
            val enabled = saving || slot.exists
            SlotTile(
                slot = slot,
                revision = revision,
                enabled = enabled,
                modifier = if (index == 0) Modifier.focusRequester(focus) else Modifier,
            ) {
                if (busy || !enabled) return@SlotTile
                busy = true
                scope.launch {
                    val ok = if (saving) actions.onSave(slot) else actions.onLoad(slot)
                    busy = false
                    actions.onMessage(if (!ok) failedText else if (saving) savedText else loadedText)
                    if (ok && !saving) {
                        actions.onResume()
                    } else {
                        revision++
                        if (ok) onBack()
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotTile(slot: StateSlot, revision: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val thumbnail by produceState<ImageBitmap?>(null, slot.thumbnailFile, revision) {
        value = withContext(Dispatchers.IO) {
            slot.thumbnailFile.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        }
    }
    val name = if (slot.isAuto) stringResource(R.string.game_state_auto, slot.index) else stringResource(R.string.game_state_slot, slot.index)
    val time = if (slot.exists) {
        val date = Date(slot.savedAt)
        "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
    } else {
        stringResource(R.string.game_state_empty)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(menuBackground(focused))
            .border(1.5.dp, menuBorder(focused), RoundedCornerShape(10.dp))
            .menuClickable(interaction, onClick)
            .padding(5.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black),
        ) {
            val image = thumbnail
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("—", color = Color.Gray)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            name,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f),
        )
        Text(time, fontSize = 10.sp, color = colors.onSurface.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun <T> ChoicePage(options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
        options.forEach { option ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val colors = MaterialTheme.colorScheme
            val isSelected = option == selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (isSelected) Modifier.focusRequester(focus) else Modifier)
                    .height(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(menuBackground(focused))
                    .border(1.5.dp, menuBorder(focused), RoundedCornerShape(10.dp))
                    .menuClickable(interaction) { onSelect(option) }
                    .padding(horizontal = 14.dp),
            ) {
                Text(label(option), fontSize = 14.sp, modifier = Modifier.weight(1f), color = colors.onSurface)
                if (isSelected) {
                    Text("✓", color = colors.primary, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private fun Modifier.menuClickable(interaction: MutableInteractionSource, onClick: () -> Unit): Modifier =
    onKeyEvent { event ->
        val confirm = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (confirm && event.type == KeyEventType.KeyUp) {
            onClick()
        }
        confirm
    }
        .focusable(interactionSource = interaction)
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)

@Composable
fun speedLabel(speed: FastForwardSpeed): String = when (speed) {
    FastForwardSpeed.Normal -> stringResource(R.string.game_speed_off)
    FastForwardSpeed.Max -> stringResource(R.string.game_speed_max)
    else -> "${speed.multiplier}×"
}

@Composable
fun filterLabel(filter: VideoFilter): String = stringResource(
    when (filter) {
        VideoFilter.Nearest -> R.string.game_filter_nearest
        VideoFilter.Bilinear -> R.string.game_filter_bilinear
        VideoFilter.Sharp -> R.string.game_filter_sharp
        VideoFilter.Crt -> R.string.game_filter_crt
        VideoFilter.Lcd -> R.string.game_filter_lcd
    },
)

@Composable
private fun discLabel(discs: DiscState, index: Int): String =
    discs.labels.getOrNull(index)?.takeIf { it.isNotBlank() } ?: stringResource(R.string.game_disc_number, index + 1, discs.count)
