package com.sinjunyoung.omega.ui.game

import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import com.sinjunyoung.omega.core.WiiController
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingMappings
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.home.BackgroundWork
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.home.PlayStatsStore
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.platform.CoreProfiles
import com.sinjunyoung.omega.game.ScreenPlacementStore
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.game.ScreenRect
import com.sinjunyoung.omega.game.SingleScreenPlacementStore
import com.sinjunyoung.omega.input.ControlProfiles
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.game.GameSettings
import com.sinjunyoung.omega.game.ScreenshotSaver
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.input.rememberGamepadConnected
import com.sinjunyoung.omega.library.CustomBoxart
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.shader.LoadedShader
import com.sinjunyoung.omega.core.libretro.LibretroGpu
import com.sinjunyoung.omega.ui.controls.ControlLayouts
import com.sinjunyoung.omega.ui.controls.ControlsScreen
import com.sinjunyoung.omega.ui.controls.PadButtons
import com.sinjunyoung.omega.ui.gpu.GpuDriverScreen
import com.sinjunyoung.omega.video.VideoSetting
import com.sinjunyoung.omega.video.VideoSettingsStore
import com.sinjunyoung.omega.ui.shader.ShaderLive
import com.sinjunyoung.omega.ui.shader.ShaderScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.ui.common.BusyCircle

private data class Launch(val count: Int, val mode: LaunchMode)

@Composable
fun GameScreen(rom: RomEntry, onExit: () -> Unit, debugShader: String? = null, autoExitMs: Long? = null) {
    PlayTimeRecorder(rom.key)
    val appContext = LocalContext.current.applicationContext
    DisposableEffect(Unit) {
        BackgroundWork.gameStarted(appContext)
        onDispose { BackgroundWork.gameEnded(appContext) }
    }
    var launch by remember(rom) { mutableStateOf(Launch(0, LaunchMode.First)) }
    key(launch) {
        GameSession(
            rom = rom,
            mode = launch.mode,
            onRelaunch = { mode -> launch = Launch(launch.count + 1, mode) },
            onExit = onExit,
            debugShader = debugShader,
            autoExitMs = autoExitMs,
        )
    }
}

@Composable
private fun GameSession(rom: RomEntry, mode: LaunchMode, onRelaunch: (LaunchMode) -> Unit, onExit: () -> Unit, debugShader: String?, autoExitMs: Long?) {
    val context = LocalContext.current
    val paths = remember { AppPaths(context) }
    val holder = remember { GameHolder() }
    val settings = remember { GameSettings(context) }
    val gameRun = remember { GameRun(context, rom, mode, holder, debugShader) }
    val state by gameRun.state.collectAsState()
    var menuOpen by remember { mutableStateOf(false) }
    val videoStore = remember { VideoSettingsStore(context) }
    val gameScope = remember(rom) { SettingScope.Game(rom.system, rom.key) }
    var filter by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Filter).value) }
    var speed by remember { mutableStateOf(FastForwardSpeed.Normal) }

    DisposableEffect(holder) {
        holder.onMenuRequested = { if (state is GameUiState.Running) menuOpen = true }
        onDispose { holder.onMenuRequested = null }
    }

    var discs by remember { mutableStateOf<DiscState?>(null) }
    val dualCapable = rom.system.isDualScreen
    rom.system.bottomScreen?.let { holder.bottomScreen = it }
    val controlProfiles = remember { ControlProfiles(context) }
    LaunchedEffect(rom) { GamepadInput.bindings = controlProfiles.bindings(rom) }
    var controlsOpen by remember { mutableStateOf(false) }
    var shadersOpen by remember { mutableStateOf(false) }
    var gpuOpen by remember { mutableStateOf(false) }
    var menuPage by remember { mutableStateOf(MenuPage.Main) }
    val shaderName by gameRun.shaderName.collectAsState()
    var dsLayout by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Layout).value) }
    val placementStore = remember { ScreenPlacementStore(context) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var layoutEditing by remember { mutableStateOf(false) }
    var fit by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Fit).value) }
    val singleStore = remember { SingleScreenPlacementStore(context) }
    var singleRect by remember { mutableStateOf<ScreenRect?>(null) }
    var fitEditing by remember { mutableStateOf(false) }
    LaunchedEffect(landscape) { singleRect = singleStore.resolve(gameScope, landscape) }
    val chosenCore by gameRun.core.collectAsState()
    val coreId = chosenCore?.id
    val profile = CoreProfiles.of(coreId)
    val graphicsChoices = CoreProfiles.scales(rom.system, coreId)
    var graphics by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Scale).value) }
    val rendererChoices = CoreProfiles.renderers(rom.system, coreId)
    var renderer by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Renderer).value) }
    val graphicsChanged = stringResource(R.string.game_graphics_restart)
    val toast: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    val coreSettingStore = remember { CoreSettingsStore(context) }
    // Read again when the key settings close, since the Wii controller chosen there changes the pad.
    val touchPad = remember(rom, controlsOpen) {
        val wii = WiiController.of(coreSettingStore.resolve(gameScope, CoreSetting.WiiControllerSetting).value) ?: WiiController.DEFAULT
        ControlLayouts.padFor(rom.system, wii)
    }
    // The core's settings as the menu shows them: read when the core is chosen, and again when one changes
    var coreSettings by remember(chosenCore) { mutableStateOf(chosenCore?.coreSettings.orEmpty()) }
    val settingTarget = chosenCore?.settingTarget
    val settingEnv = remember(rom) { SettingEnv(context, rom.system, rom, CoreChoices(context, paths), paths.system) }

    var screensSwapped by remember { mutableStateOf(false) }
    DisposableEffect(holder) {
        holder.onSwapRequested = {
            if (state is GameUiState.Running && dualCapable && CoreProfiles.of(coreId).layoutSupported) {
                screensSwapped = !screensSwapped
            }
        }
        onDispose { holder.onSwapRequested = null }
    }

    var dualScreenEnabled by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.DualScreen).value) }
    var showFps by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.ShowFps).value) }
    var secondaryName by remember { mutableStateOf<String?>(null) }
    val dualScreenShown = stringResource(R.string.game_dual_screen_shown)
    DualScreenEffect(enabled = dualCapable && dualScreenEnabled, holder = holder) { display ->
        secondaryName = display?.name
        val current = CoreProfiles.of(coreId)
        holder.setOptions(if (display != null) current.layoutOptions(DsLayout.TopBottom) else current.layoutOptions(dsLayout, screensSwapped))
        if (display != null) {
            toast(dualScreenShown.format(display.name))
        }
    }

    LaunchedEffect(menuOpen) {
        Log.i(GAME_TAG, "Menu open: $menuOpen")
        holder.setMenuOpen(menuOpen)
        if (!menuOpen) {
            controlsOpen = false
            shadersOpen = false
            gpuOpen = false
            layoutEditing = false
            fitEditing = false
            menuPage = MenuPage.Main
        }
        if (menuOpen) {
            discs = holder.discs()
        }
    }

    LaunchedEffect(rom) {
        // The video settings as they are now; the steps and their order are GameRun's
        val choices = LaunchChoices(
            filter = filter,
            graphics = graphics,
            renderer = renderer,
            dsLayout = dsLayout,
            secondaryScreen = dualScreenEnabled && secondaryDisplay(context) != null,
        )
        gameRun.start(choices) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    // The smoke test's cycles: the game closes by itself a moment after it runs (or at once when it failed)
    LaunchedEffect(state is GameUiState.Running, state is GameUiState.Failed) {
        if (autoExitMs != null && (state is GameUiState.Running || state is GameUiState.Failed)) {
            delay(autoExitMs)
            onExit()
        }
    }

    LaunchedEffect(dsLayout, landscape, coreId) {
        val custom = dualCapable && dsLayout == DsLayout.Custom && coreId != null && CoreProfiles.of(coreId).layoutSupported
        holder.useCustomLayout(custom, if (custom) placementStore.load(rom.system, landscape) else null)
    }

    LaunchedEffect(screensSwapped) {
        holder.applySwap(screensSwapped)
        if (dualCapable && !holder.dualScreen) {
            holder.setOptions(CoreProfiles.of(coreId).layoutOptions(dsLayout, screensSwapped))
        }
    }

    DisposableEffect(holder) {
        onDispose { holder.release() }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, holder) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> holder.setPaused(true)
                Lifecycle.Event.ON_RESUME -> holder.setPaused(false)
                Lifecycle.Event.ON_STOP -> holder.saveAutoState()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler {
        if (state is GameUiState.Running) menuOpen = !menuOpen else onExit()
    }
    ImmersiveMode()

    var textInputRequested by remember { mutableStateOf(false) }
    var keyboardVisible by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var acceptsKeyboard by remember { mutableStateOf(false) }
    LaunchedEffect(state is GameUiState.Running) {
        if (state !is GameUiState.Running) {
            return@LaunchedEffect
        }
        acceptsKeyboard = holder.acceptsKeyboard()
        while (acceptsKeyboard) {
            val requested = holder.textInputRequested()
            if (requested != textInputRequested) {
                keyboardVisible = requested
            }
            textInputRequested = requested
            delay(KEYBOARD_POLL_MS)
        }
    }

    // An error the core asked the player to see: mkxp-z stops on a game's script error and only
    // says so this way, which left a black screen
    var coreError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state is GameUiState.Running) {
        if (state !is GameUiState.Running) {
            return@LaunchedEffect
        }
        while (true) {
            holder.takeErrorMessage()?.let { message ->
                Log.w(GAME_TAG, "Core error: $message")
                coreError = coreError?.let { "$it\n$message" } ?: message
            }
            delay(CORE_ERROR_POLL_MS)
        }
    }
    coreError?.let { message ->
        AlertDialog(
            onDismissRequest = { coreError = null },
            title = { Text(stringResource(R.string.game_core_error_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(message, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    coreError = null
                    onExit()
                }) { Text(stringResource(R.string.game_menu_exit)) }
            },
            dismissButton = { TextButton(onClick = { coreError = null }) { Text(stringResource(R.string.game_core_error_close)) } },
        )
    }

    val actions = GameMenuActions(
        onResume = { menuOpen = false },
        onSave = { slot -> holder.saveState(slot).also { Log.i(GAME_TAG, "Save state slot ${slot.index}: $it") } },
        onLoad = { slot -> holder.loadState(slot).also { Log.i(GAME_TAG, "Load state slot ${slot.index}: $it") } },
        onSpeed = {
            speed = it
            if (it != FastForwardSpeed.Normal) {
                settings.fastForwardSpeed = it
            }
            holder.setFastForward(it)
        },
        onFilter = {
            filter = it
            videoStore.set(gameScope, VideoSetting.Filter, it)
            holder.setFilter(it)
        },
        onDisc = { index -> holder.setDisc(index).also { Log.i(GAME_TAG, "Disc $index: $it") } },
        onGraphics = {
            graphics = it
            videoStore.set(gameScope, VideoSetting.Scale, it)
            if (profile.scaleAppliesLive) {
                holder.setOptions(it.options(context, rom.system, coreId))
                holder.setSourceScale(it.sourceScale(context, rom.system, coreId))
            } else {
                toast(graphicsChanged)
            }
        },
        onRenderer = {
            renderer = it
            videoStore.set(gameScope, VideoSetting.Renderer, it)
            toast(graphicsChanged)
        },
        onDualScreen = {
            dualScreenEnabled = !dualScreenEnabled
            videoStore.set(gameScope, VideoSetting.DualScreen, dualScreenEnabled)
        },
        onShowFps = {
            showFps = !showFps
            videoStore.set(gameScope, VideoSetting.ShowFps, showFps)
        },
        onFit = {
            fit = it
            videoStore.set(gameScope, VideoSetting.Fit, it)
            if (it == ScreenFit.Custom) {
                fitEditing = true
            }
        },
        onLayout = {
            dsLayout = it
            videoStore.set(gameScope, VideoSetting.Layout, it)
            holder.setOptions(profile.layoutOptions(it, screensSwapped))
            if (it == DsLayout.Custom) {
                layoutEditing = true
            }
        },
        onScreenshot = {
            val frame = holder.capture()
            frame != null && withContext(Dispatchers.IO) { ScreenshotSaver(context).save(frame, rom.displayTitle) }
        },
        onThumbnail = {
            val frame = holder.capture()
            frame != null && withContext(Dispatchers.IO) { CustomBoxart.save(paths.userRoot, rom, frame) }
        },
        onReset = { onRelaunch(LaunchMode.Reset) },
        onKeyboard = if (acceptsKeyboard) {
            {
                keyboardVisible = !keyboardVisible
                menuOpen = false
            }
        } else {
            null
        },
        onControls = { controlsOpen = true },
        onCoreSetting = { setting, value ->
            coreSettingStore.set(gameScope, setting, value)
            AutoSaveNotice.onChanged(context, setting, value)
            settingTarget?.let { coreSettings = coreSettingStore.values(gameScope, it, settingEnv) }
            if (setting == CoreSetting.AudioLatency) {
                value.toIntOrNull()?.let(holder::setAudioLatency)
            } else if (setting.appliesLive) {
                CoreSettingMappings.options(coreId, setting, value).takeIf { it.isNotEmpty() }?.let(holder::setOptions)
            } else {
                toast(graphicsChanged)
            }
        },
        onShaders = { shadersOpen = true },
        onGpuDriver = { gpuOpen = true },
        onExit = onExit,
        slots = { holder.slots() },
        onMessage = toast,
    )
    val toggleFastForward = {
        val next = if (speed == FastForwardSpeed.Normal) settings.fastForwardSpeed else FastForwardSpeed.Normal
        speed = next
        holder.setFastForward(next)
    }

    var hotkeySlot by remember { mutableIntStateOf(1) }
    DisposableEffect(holder) {
        holder.onHotkeyAction = action@{ control ->
            if (state !is GameUiState.Running || menuOpen) {
                return@action
            }
            if (control in STATE_HOTKEYS && !CoreProfiles.of(coreId).supportsStates) {
                return@action
            }
            when (control) {
                InputControl.Quit -> onExit()
                InputControl.SaveState, InputControl.LoadState -> {
                    val index = hotkeySlot
                    scope.launch {
                        val slot = holder.slots().firstOrNull { it.index == index } ?: return@launch
                        val saving = control == InputControl.SaveState
                        val ok = if (saving) holder.saveState(slot) else holder.loadState(slot)
                        Log.i(GAME_TAG, "Hotkey ${if (saving) "save" else "load"} slot $index: $ok")
                        toast(
                            when {
                                !ok -> context.getString(R.string.game_state_failed)
                                saving -> context.getString(R.string.game_hotkey_saved, index)
                                else -> context.getString(R.string.game_hotkey_loaded, index)
                            },
                        )
                    }
                }
                InputControl.SlotPrevious, InputControl.SlotNext -> {
                    val count = StateStore.SLOT_COUNT
                    val step = if (control == InputControl.SlotNext) 1 else -1
                    hotkeySlot = (hotkeySlot - 1 + step + count) % count + 1
                    toast(context.getString(R.string.game_state_slot, hotkeySlot))
                }
                InputControl.FastForward -> toggleFastForward()
                else -> Unit
            }
        }
        onDispose { holder.onHotkeyAction = null }
    }

    val showTouch = !rememberGamepadConnected()
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        when (val current = state) {
            GameUiState.Waiting -> CenterStatus(stringResource(if (mode == LaunchMode.First) R.string.game_loading else R.string.game_restarting), null)
            is GameUiState.Preparing -> CenterStatus(
                stringResource(
                    when {
                        current.firmware -> R.string.game_downloading_firmware
                        mode == LaunchMode.First -> R.string.game_downloading_core
                        else -> R.string.game_restarting
                    },
                ),
                current.progress,
            )
            GameUiState.Loading -> CenterStatus(stringResource(if (mode == LaunchMode.First) R.string.game_loading else R.string.game_restarting), null)
            is GameUiState.AskAddOns -> AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.game_ps3_addons_title)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(stringResource(R.string.game_ps3_addons_message, current.names.size))
                        for (name in current.names) {
                            Text(name, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { gameRun.answerAddOns(true) }) { Text(stringResource(R.string.game_ps3_addons_install)) } },
                dismissButton = { TextButton(onClick = { gameRun.answerAddOns(false) }) { Text(stringResource(R.string.game_ps3_addons_skip)) } },
            )
            is GameUiState.Failed -> FailureView(current, onExit)
            is GameUiState.Running -> {
                var touches by remember { mutableIntStateOf(0) }
                val shoulderOverlap = showTouch && LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                Box(
                    modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Press) {
                                    touches++
                                }
                            }
                        }
                    },
                ) {
                    RunningLayout(holder, touchPad, holder.aspectRatio, showTouch, holder.customLayout && !holder.dualScreen, if (dualCapable) ScreenFit.Original else fit, singleRect)
                }
                if (showFps) {
                    FpsCounter(belowShoulders = shoulderOverlap, frames = holder::gameFrames)
                }
                GameKeyboard(
                    visible = keyboardVisible && !menuOpen,
                    onText = holder.keyboard::sync,
                    onKey = holder.keyboard::press,
                    onOpened = holder.keyboard::reset,
                    onDismissed = { keyboardVisible = false },
                )
                GameOverlayButtons(
                    fastForward = speed != FastForwardSpeed.Normal,
                    touches = touches,
                    onMenu = { menuOpen = true },
                    onFastForward = toggleFastForward,
                )
                if (menuOpen && !controlsOpen && !shadersOpen && !gpuOpen && !layoutEditing && !fitEditing) {
                    GameMenu(
                        title = rom.displayTitle,
                        speed = speed,
                        filter = filter,
                        discs = discs,
                        layout = if (dualCapable && !holder.dualScreen && profile.layoutSupported) dsLayout else null,
                        fit = if (dualCapable) null else fit,
                        graphics = graphics.takeIf { graphicsChoices.isNotEmpty() },
                        graphicsChoices = graphicsChoices,
                        graphicsLabel = { it.label(context, rom.system) },
                        renderer = renderer.takeIf { rendererChoices.isNotEmpty() },
                        rendererChoices = rendererChoices,
                        dualScreen = if (dualCapable && (secondaryName != null || !dualScreenEnabled)) dualScreenEnabled else null,
                        showFps = showFps,
                        shaderName = shaderName,
                        coreSettings = coreSettings,
                        states = profile.supportsStates,
                        page = menuPage,
                        onPage = { menuPage = it },
                        actions = actions,
                    )
                }
                if (menuOpen && layoutEditing && holder.customLayout) {
                    ScreenLayoutEditor(
                        aspects = holder.screenAspects,
                        nativeWidths = rom.system.screenWidth.toFloat().let { floatArrayOf(it, it * (holder.bottomScreen.endInclusive - holder.bottomScreen.start)) },
                        initial = holder.customPlacement,
                        onPreview = { holder.useCustomLayout(true, it) },
                        onCancel = {
                            holder.useCustomLayout(true, placementStore.load(rom.system, landscape))
                            layoutEditing = false
                        },
                        onSave = {
                            placementStore.save(rom.system, landscape, it)
                            holder.useCustomLayout(true, it)
                            menuOpen = false
                        },
                    )
                }
                if (menuOpen && fitEditing && !dualCapable) {
                    SingleScreenEditor(
                        aspect = holder.aspectRatio,
                        initial = singleRect,
                        onPreview = { singleRect = it },
                        onCancel = {
                            singleRect = singleStore.resolve(gameScope, landscape)
                            fitEditing = false
                        },
                        onSave = {
                            singleStore.save(gameScope, landscape, it)
                            singleRect = it
                            menuOpen = false
                        },
                    )
                }
                if (menuOpen && shadersOpen) {
                    ShaderScreen(
                        scopes = SettingScope.chainFor(rom),
                        gameTitle = rom.displayTitle,
                        live = object : ShaderLive {
                            override fun apply(shader: LoadedShader?) {
                                holder.setShader(shader)
                                gameRun.shaderName.value = shader?.name
                            }

                            override fun setParameter(name: String, value: Float) {
                                holder.setShaderParameter(name, value)
                            }

                            override suspend fun error(): String? = holder.shaderError()
                        },
                        onClose = { shadersOpen = false },
                    )
                }
                if (menuOpen && gpuOpen) {
                    GpuDriverScreen(
                        scopes = SettingScope.chainFor(rom),
                        gameTitle = rom.displayTitle,
                        currentInfo = remember { LibretroGpu.info() },
                        inGame = true,
                        onClose = { gpuOpen = false },
                    )
                }
                if (menuOpen && controlsOpen) {
                    ControlsScreen(
                        scopes = SettingScope.chainFor(rom),
                        gameTitle = rom.displayTitle,
                        onClose = {
                            controlsOpen = false
                            GamepadInput.bindings = controlProfiles.bindings(rom)
                            val wii = coreSettingStore.resolve(gameScope, CoreSetting.WiiControllerSetting).value
                            holder.setOptions(CoreSettingMappings.options(coreId, CoreSetting.WiiControllerSetting, wii))
                        },
                    )
                }
            }
        }
    }
}

private const val GAME_TAG = "OmegaGame"

private const val KEYBOARD_POLL_MS = 150L
private const val CORE_ERROR_POLL_MS = 500L

private val STATE_HOTKEYS = setOf(InputControl.SaveState, InputControl.LoadState, InputControl.SlotPrevious, InputControl.SlotNext)
