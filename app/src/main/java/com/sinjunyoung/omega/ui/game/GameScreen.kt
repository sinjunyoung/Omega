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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import com.sinjunyoung.omega.core.WiiController
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingMappings
import com.sinjunyoung.omega.coresetting.CoreSettingValue
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.coresetting.SettingTarget
import com.sinjunyoung.omega.gamedb.GameDatabase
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
import com.sinjunyoung.omega.RestartActivity
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.CoreDescriptor
import com.sinjunyoung.omega.core.CoreFactory
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.Ps1SystemFolder
import com.sinjunyoung.omega.core.UnsupportedCoreException
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.CoreLifecycle
import com.sinjunyoung.omega.home.PlayStatsStore
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.platform.CoreProfiles
import com.sinjunyoung.omega.game.ScreenPlacementStore
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.game.ScreenRect
import com.sinjunyoung.omega.game.SingleScreenPlacementStore
import com.sinjunyoung.omega.game.StateSlot
import com.sinjunyoung.omega.input.ControlProfiles
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.game.GameSettings
import com.sinjunyoung.omega.game.ScreenshotSaver
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.input.rememberGamepadConnected
import com.sinjunyoung.omega.library.CustomBoxart
import com.sinjunyoung.omega.library.FolderGames
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomPreparer
import com.sinjunyoung.omega.shader.LoadedShader
import com.sinjunyoung.omega.shader.ShaderChoices
import com.sinjunyoung.omega.shader.ShaderLoader
import com.sinjunyoung.omega.shader.ShaderPack
import com.sinjunyoung.omega.shader.ShaderSelection
import com.sinjunyoung.omega.core.libretro.LibretroGpu
import com.sinjunyoung.omega.gpu.GpuDriverSelection
import com.sinjunyoung.omega.ui.controls.ControlLayouts
import com.sinjunyoung.omega.ui.controls.ControlsScreen
import com.sinjunyoung.omega.ui.controls.PadButtons
import com.sinjunyoung.omega.ui.gpu.GpuDriverScreen
import com.sinjunyoung.omega.video.VideoSetting
import com.sinjunyoung.omega.video.VideoSettingsStore
import com.sinjunyoung.omega.ui.shader.ShaderLive
import com.sinjunyoung.omega.ui.shader.ShaderScreen
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.ui.common.BusyCircle

private enum class LaunchMode { First, Reset }

private data class Launch(val count: Int, val mode: LaunchMode)

@Composable
fun GameScreen(rom: RomEntry, onExit: () -> Unit, debugShader: String? = null) {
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
        )
    }
}

/**
 * Adds the time the game screen is in the foreground to the game's play time. Pausing (screen off, sleep, another app on
 * top) stops the count, so sleep isn't counted; each pause writes what was counted, so a crash loses little. A restart
 * from the menu keeps counting.
 */
@Composable
private fun PlayTimeRecorder(rom: String) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(rom, owner) {
        val stats = PlayStatsStore.get(AppPaths(context).data)
        var since = -1L
        fun flush() {
            if (since >= 0L) {
                val now = SystemClock.elapsedRealtime()
                val played = now - since
                // On the play database's thread (a failure is logged there): plays.db is on shared storage
                stats.later { addTime(rom, played) }
                since = now
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> since = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_PAUSE -> {
                    flush()
                    since = -1L
                }
                else -> Unit
            }
        }
        // Adding the observer delivers ON_RESUME at once when the screen is already resumed.
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            flush()
        }
    }
}

@Composable
private fun GameSession(rom: RomEntry, mode: LaunchMode, onRelaunch: (LaunchMode) -> Unit, onExit: () -> Unit, debugShader: String?) {
    val context = LocalContext.current
    val paths = remember { AppPaths(context) }
    val holder = remember { GameHolder() }
    val settings = remember { GameSettings(context) }
    var state by remember { mutableStateOf<GameUiState>(GameUiState.Preparing(null)) }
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
    var shaderName by remember { mutableStateOf<String?>(null) }
    val shaderPack = remember { ShaderPack(context) }
    val shaderChoices = remember { ShaderChoices(context) }
    var dsLayout by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Layout).value) }
    val placementStore = remember { ScreenPlacementStore(context) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var layoutEditing by remember { mutableStateOf(false) }
    var fit by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Fit).value) }
    val singleStore = remember { SingleScreenPlacementStore(context) }
    var singleRect by remember { mutableStateOf<ScreenRect?>(null) }
    var fitEditing by remember { mutableStateOf(false) }
    LaunchedEffect(landscape) { singleRect = singleStore.resolve(gameScope, landscape) }
    var coreId by remember { mutableStateOf<String?>(null) }
    val profile = CoreProfiles.of(coreId)
    val graphicsChoices = CoreProfiles.scales(rom.system, coreId)
    var graphics by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Scale).value) }
    val rendererChoices = CoreProfiles.renderers(rom.system, coreId)
    var renderer by remember { mutableStateOf(videoStore.resolve(gameScope, VideoSetting.Renderer).value) }
    val graphicsChanged = stringResource(R.string.game_graphics_restart)
    val coreSettingStore = remember { CoreSettingsStore(context) }
    // Read again when the key settings close, since the Wii controller chosen there changes the pad.
    val touchPad = remember(rom, controlsOpen) {
        val wii = WiiController.of(coreSettingStore.resolve(gameScope, CoreSetting.WiiControllerSetting).value) ?: WiiController.DEFAULT
        ControlLayouts.padFor(rom.system, wii)
    }
    var coreSettings by remember { mutableStateOf<List<CoreSettingValue>>(emptyList()) }
    var settingTarget by remember { mutableStateOf<SettingTarget?>(null) }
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
            Toast.makeText(context, dualScreenShown.format(display.name), Toast.LENGTH_SHORT).show()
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
        // The game closed before is torn down first (CoreLifecycle). A core can take long there
        // (Azahar waited for its whole backlog of pipeline compiles), and waiting for it until the
        // system killed the app lost the game asked for too: past the limit the app restarts
        // into this game instead
        val waitStarted = SystemClock.elapsedRealtime()
        if (!CoreLifecycle.idle(PREVIOUS_CORE_NOTICE_MS)) {
            Log.w(GAME_TAG, "Previous core still closing after $PREVIOUS_CORE_NOTICE_MS ms")
            Toast.makeText(context, context.getString(R.string.game_previous_core_closing), Toast.LENGTH_LONG).show()
            if (!CoreLifecycle.idle(PREVIOUS_CORE_LIMIT_MS - PREVIOUS_CORE_NOTICE_MS)) {
                Log.w(GAME_TAG, "Previous core still closing after $PREVIOUS_CORE_LIMIT_MS ms: restarting the app into ${rom.file.name}")
                RestartActivity.restart(context, rom.file.path)
                return@LaunchedEffect
            }
        }
        val waited = SystemClock.elapsedRealtime() - waitStarted
        if (waited > 100) {
            Log.i(GAME_TAG, "Waited $waited ms for the previous core to close")
        }
        // Anything thrown while setting the game up (settings, core choice, files) is a failed
        // start on screen, not an exception that ends the app
        try {
            holder.autoSaveEnabled = { coreSettingStore.isOn(gameScope, CoreSetting.AutoSaveState) }
            val descriptor = CoreChoices(context, paths).resolve(rom)
            GpuDriverSelection.apply(context, rom)?.let { Log.i(GAME_TAG, "GPU driver: ${it.name} (${it.libraryName})") }
            if (descriptor == null) {
                state = GameUiState.Failed(GameFailure.NoCore, rom.system.name)
                return@LaunchedEffect
            }
            coreId = descriptor.id
            val board = if (rom.system == GameSystem.ARCADE) withContext(Dispatchers.IO) { runCatching { GameDatabase.get(context).arcadeBoard(rom.title) }.getOrNull() } else null
            val target = SettingTarget(rom.system, descriptor.id, game = true, board = board)
            settingTarget = target
            coreSettings = coreSettingStore.values(gameScope, target, settingEnv)
            val store = StateStore(paths.states, rom, descriptor.id)
            val layout = if (dualScreenEnabled && secondaryDisplay(context) != null) DsLayout.TopBottom else dsLayout
            val launchProfile = CoreProfiles.of(descriptor.id)
            val layoutOptions = if (dualCapable) launchProfile.layoutOptions(layout) else emptyMap()
            val graphicsOptions = graphics.options(context, rom.system, descriptor.id).also {
                Log.i(GAME_TAG, "Graphics: ${graphics.resolve(context, rom.system)} $it")
            }
            holder.setSourceScale(graphics.sourceScale(context, rom.system, descriptor.id))
            val options = layoutOptions + graphicsOptions + launchProfile.rendererOptions(renderer) + coreSettingStore.options(gameScope, rom.system, descriptor.id)
            val systemDir = withContext(Dispatchers.IO) { Ps1SystemFolder(context, paths.system).systemDirFor(rom) }
            if (RomPreparer.networkFolder(rom) != null) {
                Toast.makeText(context, context.getString(R.string.game_network_folder_copy), Toast.LENGTH_LONG).show()
            }
            state = startGame(rom, descriptor, paths, systemDir, holder, store.takeIf { launchProfile.supportsStates }, filter, options) { state = it }
            Log.i(GAME_TAG, "Game state: $state")
            if (state is GameUiState.Running && withContext(Dispatchers.IO) { FolderGames.isCompressedRgssArchive(rom) }) {
                Log.i(GAME_TAG, "Compressed RGSS zip: ${rom.file.name}")
                Toast.makeText(context, context.getString(R.string.game_rgss_compressed), Toast.LENGTH_LONG).show()
            }
            if (state is GameUiState.Running && withContext(Dispatchers.IO) { FolderGames.isCompressedVitaArchive(rom) }) {
                Log.i(GAME_TAG, "Compressed Vita archive: ${rom.file.name}")
                Toast.makeText(context, context.getString(R.string.game_vita_compressed), Toast.LENGTH_LONG).show()
            }
            if (state is GameUiState.Running) {
                val selections = debugShader?.let { listOf(ShaderSelection(it, emptyMap())) } ?: shaderChoices.selections(rom)
                if (selections.isNotEmpty()) {
                    val paths = selections.joinToString(" + ") { it.path }
                    val loaded = withContext(Dispatchers.IO) {
                        if (debugShader != null && !shaderPack.installed) {
                            runCatching { shaderPack.install(shaderPack.remoteVersion()) {} }
                                .onFailure { Log.w(GAME_TAG, "Shader pack download failed: ${it.message}") }
                        }
                        runCatching { ShaderLoader.load(shaderPack, selections) }
                            .onFailure { Log.w(GAME_TAG, "Shader $paths: ${it.message}") }
                            .getOrNull()
                    }
                    holder.setShader(loaded)
                    shaderName = loaded?.name
                    Log.i(GAME_TAG, "Shader: $paths loaded=${loaded != null}")
                }
            }
            val auto = store.slot(StateSlot.AUTO_SLOT)
            if (state is GameUiState.Running && mode == LaunchMode.First && launchProfile.supportsStates && coreSettingStore.isOn(gameScope, CoreSetting.AutoSaveState) && auto.exists) {
                repeat(AUTO_LOAD_ATTEMPTS) {
                    if (holder.loadState(auto)) {
                        Log.i(GAME_TAG, "Auto state loaded")
                        return@LaunchedEffect
                    }
                    delay(AUTO_LOAD_RETRY_MS)
                }
                Log.w(GAME_TAG, "Auto state could not be loaded")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(GAME_TAG, "Starting ${rom.file.path} failed", e)
            // Past the start (shader, auto state) the game keeps running without that step
            if (state !is GameUiState.Running) {
                state = GameUiState.Failed(GameFailure.LoadFailed, e.message ?: rom.file.name)
            }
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
                Lifecycle.Event.ON_STOP -> CoreLifecycle.run { holder.saveAutoState() }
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
                Toast.makeText(context, graphicsChanged, Toast.LENGTH_SHORT).show()
            }
        },
        onRenderer = {
            renderer = it
            videoStore.set(gameScope, VideoSetting.Renderer, it)
            Toast.makeText(context, graphicsChanged, Toast.LENGTH_SHORT).show()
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
            if (setting.appliesLive) {
                CoreSettingMappings.options(coreId, setting, value).takeIf { it.isNotEmpty() }?.let(holder::setOptions)
            } else {
                Toast.makeText(context, graphicsChanged, Toast.LENGTH_SHORT).show()
            }
        },
        onShaders = { shadersOpen = true },
        onGpuDriver = { gpuOpen = true },
        onExit = onExit,
        slots = { holder.slots() },
        onMessage = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() },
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
            val toast = { text: String -> Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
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
                                shaderName = shader?.name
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

@Composable
private fun RunningLayout(
    holder: GameHolder,
    pad: PadButtons,
    aspectRatio: Float,
    showTouch: Boolean,
    custom: Boolean,
    fit: ScreenFit,
    singleRect: ScreenRect?,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    if (fit == ScreenFit.Stretch || (fit == ScreenFit.Custom && singleRect != null)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val area = if (fit == ScreenFit.Custom && singleRect != null) singleRect else ScreenRect(0f, 0f, 1f, 1f)
            GameSurface(
                holder = holder,
                modifier = Modifier
                    .offset(x = maxWidth * area.left, y = maxHeight * area.top)
                    .size(width = maxWidth * area.width, height = maxHeight * area.height),
            )
            if (showTouch) {
                if (landscape) {
                    LandscapeTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
                } else {
                    PortraitTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog, modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
                }
            }
        }
        return
    }

    if (custom) {
        Box(modifier = Modifier.fillMaxSize()) {
            GameSurface(holder = holder, modifier = Modifier.fillMaxSize())
            if (showTouch) {
                if (landscape) {
                    LandscapeTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
                } else {
                    PortraitTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog, modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
                }
            }
        }
        return
    }

    if (landscape) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxHeight.value > 0f && aspectRatio > maxWidth.value / maxHeight.value
            GameSurface(
                holder = holder,
                modifier = Modifier
                    .align(Alignment.Center)
                    .then(
                        if (wide) {
                            Modifier.fillMaxWidth().aspectRatio(aspectRatio)
                        } else {
                            Modifier.fillMaxHeight().aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                        },
                    ),
            )
            if (showTouch) {
                LandscapeTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            GameSurface(
                holder = holder,
                modifier = Modifier.fillMaxWidth().aspectRatio(aspectRatio),
            )
            Spacer(modifier = Modifier.weight(1f))
            if (showTouch) {
                PortraitTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
            }
        }
    }
}

private suspend fun startGame(
    rom: RomEntry,
    descriptor: CoreDescriptor,
    paths: AppPaths,
    systemDir: File,
    holder: GameHolder,
    store: StateStore?,
    filter: VideoFilter,
    options: Map<String, String>,
    onState: (GameUiState) -> Unit,
): GameUiState {
    val core: EmulatorCore = try {
        var firmware = false
        CoreFactory(paths).create(descriptor, onSystemFiles = {
            firmware = true
            onState(GameUiState.Preparing(null, firmware = true))
        }) { onState(GameUiState.Preparing(it, firmware)) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: UnsupportedCoreException) {
        return GameUiState.Failed(GameFailure.UnsupportedCore, descriptor.displayName)
    } catch (e: Exception) {
        Log.e(GAME_TAG, "Core download failed", e)
        return GameUiState.Failed(GameFailure.DownloadFailed, e.message)
    }

    Log.i(GAME_TAG, "Core ready: ${descriptor.id}")
    var attached = false
    try {
        onState(GameUiState.Loading)
        // A game that cannot be prepared (a share gone mid-copy, a full disk) or that its core
        // throws on is a failed start, shown as such — not an exception out of the screen
        val playable = try {
            withContext(Dispatchers.IO) { RomPreparer(paths).prepare(rom) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(GAME_TAG, "Preparing ${rom.file.path} failed", e)
            return GameUiState.Failed(GameFailure.LoadFailed, e.message ?: rom.file.name)
        }
        val job = currentCoroutineContext()[Job]
        val loaded = try {
            CoreLifecycle.call {
                val ok = core.load(playable, systemDir, descriptor.saveFolder?.let { File(paths.saves, it).apply { mkdirs() } } ?: paths.saves, options)
                if (ok && job?.isActive == false) {
                    core.unload()
                    false
                } else {
                    ok
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(GAME_TAG, "Loading ${rom.file.path} failed", e.cause ?: e)
            false
        }
        currentCoroutineContext().ensureActive()
        val info = core.videoInfo
        if (!loaded || info == null) {
            return GameUiState.Failed(GameFailure.LoadFailed, rom.file.name)
        }
        holder.attach(core, store, filter)
        attached = true
        return GameUiState.Running(info)
    } finally {
        if (!attached) {
            CoreLifecycle.run { core.unload() }
        }
    }
}

@Composable
private fun CenterStatus(message: String, progress: Float?) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress != null) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(200.dp))
        } else {
            BusyCircle()
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(message, color = Color.White)
    }
}

@Composable
private fun FailureView(state: GameUiState.Failed, onExit: () -> Unit) {
    val message = when (state.reason) {
        GameFailure.NoCore -> stringResource(R.string.game_error_no_core)
        GameFailure.UnsupportedCore -> stringResource(R.string.game_error_unsupported_core)
        GameFailure.DownloadFailed -> stringResource(R.string.game_error_download)
        GameFailure.LoadFailed -> stringResource(R.string.game_error_load)
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Color.White)
        state.detail?.let {
            Spacer(modifier = Modifier.height(8.dp))
            Text(it, color = Color.Gray)
        }
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onExit) { Text(stringResource(R.string.common_back)) }
    }
}

private const val GAME_TAG = "OmegaGame"
private const val PREVIOUS_CORE_NOTICE_MS = 2_000L
private const val PREVIOUS_CORE_LIMIT_MS = 10_000L

private const val KEYBOARD_POLL_MS = 150L



private const val AUTO_LOAD_ATTEMPTS = 10
private const val AUTO_LOAD_RETRY_MS = 500L

private val STATE_HOTKEYS = setOf(InputControl.SaveState, InputControl.LoadState, InputControl.SlotPrevious, InputControl.SlotNext)
