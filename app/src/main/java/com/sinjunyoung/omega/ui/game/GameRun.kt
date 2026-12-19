package com.sinjunyoung.omega.ui.game

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.RestartActivity
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.CoreDescriptor
import com.sinjunyoung.omega.core.CoreFactory
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.Ps1SystemFolder
import com.sinjunyoung.omega.core.UnsupportedCoreException
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingValue
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.coresetting.SettingTarget
import com.sinjunyoung.omega.emulation.CoreThread
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode
import com.sinjunyoung.omega.game.StateSlot
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.gpu.GpuDriverSelection
import com.sinjunyoung.omega.library.FolderGames
import com.sinjunyoung.omega.library.Ps3AddOns
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.library.RomPreparer
import com.sinjunyoung.omega.platform.CoreProfiles
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.shader.ShaderChoices
import com.sinjunyoung.omega.shader.ShaderLoader
import com.sinjunyoung.omega.shader.ShaderPack
import com.sinjunyoung.omega.shader.ShaderSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

internal enum class LaunchMode { First, Reset }

/** The video settings a game starts with, as the game screen has them (its menu changes them while the game runs). */
internal data class LaunchChoices(
    val filter: VideoFilter,
    val graphics: GraphicsMode,
    val renderer: RendererMode,
    val dsLayout: DsLayout,
    /** Both screens shown on a second display: dual screen on, and a display there. */
    val secondaryScreen: Boolean,
)

/** What the game screen needs once the core is chosen: its id, and the settings its menu shows. */
internal data class ChosenCore(val id: String, val settingTarget: SettingTarget, val coreSettings: List<CoreSettingValue>)

/**
 * One start of a game, as a state machine ([state]): [GameUiState.Waiting] for the game before to finish closing on the
 * core thread, [GameUiState.Preparing] while the core and its firmware download, [GameUiState.Loading] while the game is
 * prepared and loaded, then [GameUiState.Running]; [GameUiState.Failed] from any of them, with why. Once running, the
 * steps after the start (the shader, the auto state) only log a failure: the game goes on without them.
 *
 * The screen draws the state and hands the running game to [holder]; this class does the steps, off the composition, so
 * the order they run in is written in one place ([start]) rather than spread over the screen's effects.
 */
internal class GameRun(
    private val context: Context,
    private val rom: RomEntry,
    private val mode: LaunchMode,
    private val holder: GameHolder,
    private val debugShader: String?,
) {
    private val paths = AppPaths(context)
    private val coreSettingStore = CoreSettingsStore(context)
    private val gameScope = SettingScope.Game(rom.system, rom.key)

    private val mutableState = MutableStateFlow<GameUiState>(GameUiState.Waiting)
    val state: StateFlow<GameUiState> = mutableState.asStateFlow()

    private val mutableCore = MutableStateFlow<ChosenCore?>(null)
    val core: StateFlow<ChosenCore?> = mutableCore.asStateFlow()

    private var addOnAnswer: CompletableDeferred<Boolean>? = null

    /** The player's answer to [GameUiState.AskAddOns]. */
    fun answerAddOns(install: Boolean) {
        addOnAnswer?.complete(install)
    }

    /** The shader shown, its name; set here at the start and by the shader screen after. */
    val shaderName = MutableStateFlow<String?>(null)

    /** Runs the start to its end state; what a step throws is a failed start, not an exception out of the screen. */
    suspend fun start(choices: LaunchChoices, notify: (String) -> Unit) {
        try {
            run(choices, notify)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Starting ${rom.file.path} failed", e)
            // Past the start (shader, auto state) the game keeps running without that step
            if (state.value !is GameUiState.Running) {
                move(GameUiState.Failed(GameFailure.LoadFailed, e.message ?: rom.file.name))
            }
        }
    }

    private suspend fun run(choices: LaunchChoices, notify: (String) -> Unit) {
        if (!waitForPrevious(notify)) {
            return
        }
        holder.autoSaveEnabled = { coreSettingStore.isOn(gameScope, CoreSetting.AutoSaveState) }
        val descriptor = CoreChoices(context, paths).resolve(rom)
        GpuDriverSelection.apply(context, rom)?.let { Log.i(TAG, "GPU driver: ${it.name} (${it.libraryName})") }
        if (descriptor == null) {
            move(GameUiState.Failed(GameFailure.NoCore, rom.system.name))
            return
        }
        val board = if (rom.system == GameSystem.ARCADE) withContext(Dispatchers.IO) { runCatching { GameDatabase.get(context).arcadeBoard(rom.title) }.getOrNull() } else null
        val target = SettingTarget(rom.system, descriptor.id, game = true, board = board)
        val settingEnv = SettingEnv(context, rom.system, rom, CoreChoices(context, paths), paths.system)
        mutableCore.value = ChosenCore(descriptor.id, target, coreSettingStore.values(gameScope, target, settingEnv))

        val profile = CoreProfiles.of(descriptor.id)
        // Off the main thread: it moves an old states folder into place
        val store = withContext(Dispatchers.IO) { StateStore(paths.states, rom, descriptor.id) }
        val layout = if (choices.secondaryScreen) DsLayout.TopBottom else choices.dsLayout
        val layoutOptions = if (rom.system.isDualScreen) profile.layoutOptions(layout) else emptyMap()
        val graphicsOptions = choices.graphics.options(context, rom.system, descriptor.id).also {
            Log.i(TAG, "Graphics: ${choices.graphics.resolve(context, rom.system)} $it")
        }
        holder.setSourceScale(choices.graphics.sourceScale(context, rom.system, descriptor.id))
        val options = layoutOptions + graphicsOptions + profile.rendererOptions(choices.renderer) + profile.fixedOptions + coreSettingStore.options(gameScope, rom.system, descriptor.id)
        val systemDir = withContext(Dispatchers.IO) { Ps1SystemFolder(context, paths.system).systemDirFor(rom) }
        if (RomPreparer.networkFolder(rom) != null) {
            notify(context.getString(R.string.game_network_folder_copy))
        }

        // A game that stops on an error later (a frame threw) shows why instead of its last frame frozen
        holder.onEmulationFailed = { message -> move(GameUiState.Failed(GameFailure.Stopped, message ?: rom.file.name)) }
        val running = load(descriptor, systemDir, store.takeIf { profile.supportsStates }, choices.filter, options)
        move(running)
        if (running !is GameUiState.Running) {
            return
        }
        coreSettingStore.resolve(gameScope, CoreSetting.AudioLatency).value.toIntOrNull()?.let(holder::setAudioLatency)

        if (withContext(Dispatchers.IO) { FolderGames.isCompressedRgssArchive(rom) }) {
            Log.i(TAG, "Compressed RGSS zip: ${rom.file.name}")
            notify(context.getString(R.string.game_rgss_compressed))
        }
        if (withContext(Dispatchers.IO) { FolderGames.isCompressedVitaArchive(rom) }) {
            Log.i(TAG, "Compressed Vita archive: ${rom.file.name}")
            notify(context.getString(R.string.game_vita_compressed))
        }
        loadShader()
        if (mode == LaunchMode.First && profile.supportsStates && coreSettingStore.isOn(gameScope, CoreSetting.AutoSaveState)) {
            loadAutoState(store.slot(StateSlot.AUTO_SLOT))
        }
    }

    /**
     * Waits for the game closed before to finish closing on the core thread. A core can take long there (Azahar waited
     * for its whole backlog of pipeline compiles), and waiting for it until the system killed the app lost the game asked
     * for too: past the limit the app restarts into this game instead, and this start ends (false).
     */
    private suspend fun waitForPrevious(notify: (String) -> Unit): Boolean {
        val waitStarted = SystemClock.elapsedRealtime()
        if (!CoreThread.idle(PREVIOUS_CORE_NOTICE_MS)) {
            Log.w(TAG, "Previous core still closing after $PREVIOUS_CORE_NOTICE_MS ms")
            notify(context.getString(R.string.game_previous_core_closing))
            if (!CoreThread.idle(PREVIOUS_CORE_LIMIT_MS - PREVIOUS_CORE_NOTICE_MS)) {
                Log.w(TAG, "Previous core still closing after $PREVIOUS_CORE_LIMIT_MS ms: restarting the app into ${rom.file.name}")
                RestartActivity.restart(context, rom.file.path)
                return false
            }
        }
        val waited = SystemClock.elapsedRealtime() - waitStarted
        if (waited > 100) {
            Log.i(TAG, "Waited $waited ms for the previous core to close")
        }
        return true
    }

    /** The core downloaded (Preparing), the game prepared and loaded (Loading); the running game is given to [holder]. */
    private suspend fun load(
        descriptor: CoreDescriptor,
        systemDir: File,
        store: StateStore?,
        filter: VideoFilter,
        options: Map<String, String>,
    ): GameUiState {
        move(GameUiState.Preparing(null))
        val core: EmulatorCore = try {
            var firmware = false
            CoreFactory(paths).create(descriptor, onSystemFiles = {
                firmware = true
                move(GameUiState.Preparing(null, firmware = true))
            }) { move(GameUiState.Preparing(it, firmware)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnsupportedCoreException) {
            return GameUiState.Failed(GameFailure.UnsupportedCore, descriptor.displayName)
        } catch (e: Exception) {
            Log.e(TAG, "Core download failed", e)
            return GameUiState.Failed(GameFailure.DownloadFailed, e.message)
        }

        Log.i(TAG, "Core ready: ${descriptor.id}")
        if (rom.system == GameSystem.PS3) {
            askAddOns(descriptor)
        }
        var attached = false
        try {
            move(GameUiState.Loading)
            // A game that cannot be prepared (a share gone mid-copy, a full disk) or that its core
            // throws on is a failed start, shown as such — not an exception out of the screen
            val playable = try {
                withContext(Dispatchers.IO) { RomPreparer(paths).prepare(rom) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Preparing ${rom.file.path} failed", e)
                return GameUiState.Failed(GameFailure.LoadFailed, e.message ?: rom.file.name)
            }
            val job = currentCoroutineContext()[Job]
            val loaded = try {
                CoreThread.call {
                    val ok = core.load(playable, systemDir, descriptor.saveFolder?.let { File(paths.saves, it).apply { mkdirs() } } ?: paths.saves, options)
                    // The screen closed while the core loaded: nothing will run or close this game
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
                Log.e(TAG, "Loading ${rom.file.path} failed", e.cause ?: e)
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
                CoreThread.post { core.unload() }
            }
        }
    }

    /** PS3: updates and DLC beside the game, not installed yet, installed by the core before it boots it if the player says so. */
    private suspend fun askAddOns(descriptor: CoreDescriptor) {
        val saves = File(paths.saves, descriptor.saveFolder ?: return)
        val found = withContext(Dispatchers.IO) { runCatching { Ps3AddOns.find(rom, saves) }.getOrDefault(emptyList()) }
        if (found.isEmpty()) {
            return
        }
        val answer = CompletableDeferred<Boolean>()
        addOnAnswer = answer
        move(GameUiState.AskAddOns(found.map { it.name }))
        val install = answer.await()
        addOnAnswer = null
        Log.i(TAG, "PS3 updates/DLC ${if (install) "to install" else "skipped"}: ${found.joinToString { it.name }}")
        withContext(Dispatchers.IO) {
            if (install) Ps3AddOns.requestInstall(saves, found) else Ps3AddOns.skip(saves, found)
        }
    }

    private suspend fun loadShader() {
        val selections = debugShader?.let { listOf(ShaderSelection(it, emptyMap())) } ?: ShaderChoices(context).selections(rom)
        if (selections.isEmpty()) {
            return
        }
        val names = selections.joinToString(" + ") { it.path }
        val shaderPack = ShaderPack(context)
        val loaded = withContext(Dispatchers.IO) {
            if (debugShader != null && !shaderPack.installed) {
                runCatching { shaderPack.install(shaderPack.remoteVersion()) {} }
                    .onFailure { Log.w(TAG, "Shader pack download failed: ${it.message}") }
            }
            runCatching { ShaderLoader.load(shaderPack, selections) }
                .onFailure { Log.w(TAG, "Shader $names: ${it.message}") }
                .getOrNull()
        }
        holder.setShader(loaded)
        shaderName.value = loaded?.name
        Log.i(TAG, "Shader: $names loaded=${loaded != null}")
    }

    private suspend fun loadAutoState(auto: StateSlot) {
        if (!withContext(Dispatchers.IO) { auto.exists }) {
            return
        }
        repeat(AUTO_LOAD_ATTEMPTS) {
            if (holder.loadState(auto)) {
                Log.i(TAG, "Auto state loaded")
                return
            }
            delay(AUTO_LOAD_RETRY_MS)
        }
        Log.w(TAG, "Auto state could not be loaded")
    }

    /** The one place the state changes: each move is logged, and a start that ended (running, failed) stays ended. */
    private fun move(next: GameUiState) {
        val current = mutableState.value
        val allowed = when (current) {
            GameUiState.Waiting -> true
            is GameUiState.Preparing -> next !is GameUiState.Waiting
            is GameUiState.AskAddOns -> next is GameUiState.Loading || next is GameUiState.Failed
            GameUiState.Loading -> next is GameUiState.Running || next is GameUiState.Failed
            // A running game ends only by stopping on an error
            is GameUiState.Running -> next is GameUiState.Failed && next.reason == GameFailure.Stopped
            is GameUiState.Failed -> false
        }
        if (!allowed) {
            Log.w(TAG, "Game state $current -> $next ignored")
            return
        }
        mutableState.value = next
        if (next !is GameUiState.Preparing || current !is GameUiState.Preparing) {
            Log.i(TAG, "Game state: $next")
        }
    }

    private companion object {
        const val TAG = "OmegaGame"
        const val PREVIOUS_CORE_NOTICE_MS = 2_000L
        const val PREVIOUS_CORE_LIMIT_MS = 10_000L
        const val AUTO_LOAD_ATTEMPTS = 10
        const val AUTO_LOAD_RETRY_MS = 500L
    }
}
