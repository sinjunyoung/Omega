package com.sinjunyoung.omega.ui.game

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sinjunyoung.omega.core.CapturedFrame
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.core.EmulatorCore
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.CoreThread
import com.sinjunyoung.omega.emulation.EmulationSession
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.ScreenLayoutGeometry
import com.sinjunyoung.omega.game.ScreenPlacement
import com.sinjunyoung.omega.game.ScreenRect
import com.sinjunyoung.omega.game.StateSlot
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.shader.LoadedShader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

class GameHolder : GamepadInput.Sink {
    private var core: EmulatorCore? = null
    private var session: EmulationSession? = null
    private var store: StateStore? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var backgroundPaused = false
    private var menuPaused = false
    private var filter = VideoFilter.Nearest
    private var sourceScale = 1
    private var shader: LoadedShader? = null
    private var fastForward = FastForwardSpeed.Normal

    // The Auto save setting, read when a save is due (exit, app to background): off, nothing is
    // serialized, which on heavy cores is what held up the exit and the next game's start
    @Volatile
    var autoSaveEnabled: () -> Boolean = { false }

    var onMenuRequested: (() -> Unit)? = null

    var onSwapRequested: (() -> Unit)? = null

    var onHotkeyAction: ((InputControl) -> Unit)? = null

    /** The running game stopped because a frame threw; on the main thread, with the error's message. */
    var onEmulationFailed: ((String?) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    var aspectRatio by mutableFloatStateOf(4f / 3f)
        private set

    var dualScreen by mutableStateOf(false)
        private set

    var bottomScreen: ClosedFloatingPointRange<Float> = 0f..1f

    var customLayout by mutableStateOf(false)
        private set

    var customPlacement: ScreenPlacement? = null
        private set

    var screensSwapped by mutableStateOf(false)
        private set

    private var coreAspect by mutableFloatStateOf(4f / 3f)
    private var touchRect: ScreenRect? = null
    private var secondarySurface: Surface? = null

    val screenAspects: FloatArray
        get() = floatArrayOf(coreAspect * 2f, coreAspect * 2f * (bottomScreen.endInclusive - bottomScreen.start))

    private fun updateAspect(value: Float) {
        coreAspect = value
        aspectRatio = if (dualScreen) screenAspects[if (screensSwapped) 1 else 0] else value
        applyScreens()
    }

    fun useDualScreen(enabled: Boolean) {
        dualScreen = enabled
        if (!enabled) {
            core?.attachSecondarySurface(null)
        }
        updateAspect(coreAspect)
    }

    fun useCustomLayout(enabled: Boolean, placement: ScreenPlacement?) {
        customLayout = enabled
        customPlacement = placement
        applyScreens()
    }

    fun applySwap(swapped: Boolean) {
        screensSwapped = swapped
        updateAspect(coreAspect)
    }

    private fun applyScreens() {
        val target = core
        val split = !dualScreen && customLayout && surfaceWidth > 0 && surfaceHeight > 0
        val bottomIndex = if (screensSwapped) 0 else 1
        if (dualScreen || split) {
            target?.setCrop(1 - bottomIndex, 0f, 0f, 1f, 0.5f)
            target?.setCrop(bottomIndex, bottomScreen.start, 0.5f, bottomScreen.endInclusive, 1f)
        } else {
            target?.setCrop(0, 0f, 0f, 1f, 1f)
        }
        touchRect = if (split) {
            val aspects = screenAspects
            val geometry = ScreenLayoutGeometry(surfaceWidth.toFloat(), surfaceHeight.toFloat(), aspects)
            val placement = geometry.fit(customPlacement)
            val rects = (0..1).map { index ->
                val screen = if (screensSwapped) 1 - index else index
                fitInside(placement[index], aspects[screen]).scaled(1f / surfaceWidth, 1f / surfaceHeight)
            }
            rects.forEachIndexed { index, rect -> target?.setPlacement(index, rect.left, rect.top, rect.right, rect.bottom) }
            rects[bottomIndex]
        } else {
            null
        }
        target?.setSplit(split)
        session?.requestRedraw()
    }

    private fun fitInside(rect: ScreenRect, aspect: Float): ScreenRect {
        val width = minOf(rect.width, rect.height * aspect)
        return ScreenRect.centered(rect.centerX, rect.centerY, width, width / aspect)
    }

    fun onSecondarySurfaceChanged(surface: Surface?) {
        secondarySurface = surface
        core?.attachSecondarySurface(surface)
        session?.requestRedraw()
    }

    fun setSecondaryTouch(x: Float, y: Float, pressed: Boolean) {
        if (dualScreen && !screensSwapped) {
            touchBottomScreen(x, y, pressed)
        }
    }

    private fun touchBottomScreen(u: Float, v: Float, pressed: Boolean) {
        val left = bottomScreen.start
        core?.setTouch(left + u * (bottomScreen.endInclusive - left), 0.5f + v * 0.5f, pressed)
    }

    fun setOptions(options: Map<String, String>) {
        options.forEach { (key, value) -> setOption(key, value) }
    }

    fun setOption(key: String, value: String) = postToCore { it.setOption(key, value) }

    /** [task] on the core thread: the running game's queue, or before it runs, in order with its load. */
    private fun postToCore(task: (EmulatorCore) -> Unit) {
        val target = core ?: return
        val running = session
        if (running != null) {
            running.post { task(target) }
        } else {
            CoreThread.post { task(target) }
        }
    }

    fun attach(core: EmulatorCore, store: StateStore?, filter: VideoFilter) {
        this.core = core
        this.store = store
        this.filter = filter
        core.setFilter(filter)
        core.setSourceScale(sourceScale)
        core.setShader(shader)
        surface?.let { core.attachSurface(it, surfaceWidth, surfaceHeight) }
        useDualScreen(dualScreen)
        secondarySurface?.let { core.attachSecondarySurface(it) }
        // The core's own aspect is read on the core thread, at the first frame (onAspectChanged)
        updateAspect(core.videoInfo?.aspectRatio ?: (4f / 3f))
        session = EmulationSession(core).also { started ->
            started.speed = fastForward
            // Both come on the core thread; the holder's state and the screen layout are the main thread's
            started.onAspectChanged = { value -> main.post { if (session === started) updateAspect(value) } }
            started.onFailed = { error -> main.post { if (session === started) onEmulationFailed?.invoke(error.message) } }
            started.start()
        }
        GamepadInput.attach(this)
    }

    fun onSurfaceChanged(surface: Surface, width: Int, height: Int) {
        this.surface = surface
        surfaceWidth = width
        surfaceHeight = height
        core?.attachSurface(surface, width, height)
        applyScreens()
    }

    fun onSurfaceDestroyed() {
        surface = null
        core?.detachSurface()
    }

    fun setPaused(paused: Boolean) {
        backgroundPaused = paused
        applyPause()
    }

    fun setMenuOpen(open: Boolean) {
        menuPaused = open
        GamepadInput.setSuspended(open)
        applyPause()
    }

    private fun applyPause() {
        session?.paused = backgroundPaused || menuPaused
    }

    fun setFilter(filter: VideoFilter) {
        this.filter = filter
        postAndRedraw { it.setFilter(filter) }
    }

    fun setSourceScale(scale: Int) {
        sourceScale = scale
        postAndRedraw { it.setSourceScale(scale) }
    }

    fun setShader(shader: LoadedShader?) {
        this.shader = shader
        if (session != null) {
            postAndRedraw { it.setShader(shader) }
        } else {
            core?.setShader(shader)
        }
    }

    fun setShaderParameter(name: String, value: Float) = postAndRedraw { it.setShaderParameter(name, value) }

    suspend fun shaderError(): String? = callCore("shader error") { if (it.shaderState() < 0) it.shaderError() ?: "" else null }

    fun setAudioLatency(milliseconds: Int) = postToCore { it.setAudioLatency(milliseconds) }

    fun setFastForward(speed: FastForwardSpeed) {
        fastForward = speed
        session?.speed = speed
    }

    fun framesRun(): Long = session?.framesRun ?: 0L

    fun gameFrames(): Long = core?.gameFrames() ?: 0L

    fun slots(): List<StateSlot> = store?.slots().orEmpty()

    /**
     * A save state is native memory: the core thread makes it and hands it over ([StateHandoff]), and a save given up on
     * meanwhile (the game closed) never leaves it unfreed.
     */
    suspend fun saveState(slot: StateSlot): Boolean {
        val stateStore = store ?: return false
        val handoff = StateHandoff()
        val captured = try {
            callCore("save state") {
                handoff.give(it.saveState())
                Captured(it.captureFrame())
            }
        } catch (e: CancellationException) {
            handoff.abandon()
            throw e
        }
        if (captured == null) {
            handoff.abandon()
            return false
        }
        val state = handoff.take() ?: return false
        // withContext returns only once the write ends, cancelled or not: the state is freed after it, not under it
        return state.use {
            withContext(Dispatchers.IO) {
                runCatching { stateStore.write(slot, it, captured.frame) }.onFailure { e -> Log.w(TAG, "Writing slot ${slot.index} failed", e) }.getOrDefault(false)
            }
        }
    }

    /**
     * The state read is handed to the core thread, which frees it after loading it. Freed here instead only when the load
     * never started (the game closed, the caller gone): freed under a load still queued, the core read freed memory.
     */
    suspend fun loadState(slot: StateSlot): Boolean {
        val target = core ?: return false
        val running = session ?: return false
        if (store == null) {
            return false
        }
        // Not cancellable once read: a state read and then dropped by a cancelled call would never be freed
        val state = withContext(Dispatchers.IO + NonCancellable) {
            runCatching { slot.stateFile.takeIf { it.isFile }?.let(target::readState) }.getOrNull()
        } ?: return false
        val owner = AtomicBoolean(false)
        try {
            return running.callSafely("load state") {
                if (owner.compareAndSet(false, true)) state.use { target.loadState(it) } else false
            } == true
        } finally {
            if (owner.compareAndSet(false, true)) {
                state.close()
            }
        }
    }

    suspend fun capture(): CapturedFrame? = callCore("capture") { it.captureFrame() }

    suspend fun discs(): DiscState? = callCore("discs") { it.discs() }

    suspend fun setDisc(index: Int): Boolean = callCore("set disc") { it.setDisc(index) } == true

    fun setTouch(x: Float, y: Float, pressed: Boolean) {
        if (dualScreen) {
            if (screensSwapped) {
                touchBottomScreen(x, y, pressed)
            }
            return
        }
        val rect = touchRect
        if (rect == null) {
            core?.setTouch(x, y, pressed)
            return
        }
        val u = ((x - rect.left) / rect.width).coerceIn(0f, 1f)
        val v = ((y - rect.top) / rect.height).coerceIn(0f, 1f)
        touchBottomScreen(u, v, pressed && rect.contains(x, y))
    }

    fun acceptsKeyboard(): Boolean = core?.acceptsKeyboard() == true

    fun textInputRequested(): Boolean = core?.textInputRequested() == true

    fun takeErrorMessage(): String? = core?.takeErrorMessage()

    val keyboard = KeyboardFeed({ core }, { session })

    fun setButton(button: EmulatorButton, pressed: Boolean) {
        core?.setButton(0, button, pressed)
    }

    override fun onButton(button: EmulatorButton, pressed: Boolean) {
        setButton(button, pressed)
    }

    override fun onAnalog(stick: Int, x: Float, y: Float) {
        core?.setAnalog(0, stick, x, y)
    }

    override fun onHotkey(control: InputControl) {
        when (control) {
            InputControl.Menu -> onMenuRequested?.invoke()
            InputControl.SwapScreens -> onSwapRequested?.invoke()
            InputControl.Quit,
            InputControl.SaveState,
            InputControl.LoadState,
            InputControl.SlotPrevious,
            InputControl.SlotNext,
            InputControl.FastForward,
            -> onHotkeyAction?.invoke(control)
            else -> Unit
        }
    }

    fun release() {
        GamepadInput.setSuspended(false)
        GamepadInput.detach(this)
        val target = core
        val running = session
        val stateStore = store
        core = null
        session = null
        store = null
        // On the core thread, after the work queued for the game; the next game's load waits behind it
        CoreThread.post {
            // Each step timed: a core that takes long to close holds up the next game's start
            val started = SystemClock.elapsedRealtime()
            Log.i(TAG, "Closing the game")
            saveAutoState(target, running, stateStore)
            val saved = SystemClock.elapsedRealtime()
            if (running != null) {
                running.stop(unloadCore = true)
            } else {
                target?.unload()
            }
            val closed = SystemClock.elapsedRealtime()
            Log.i(TAG, "Game closed in ${closed - started} ms (auto save ${saved - started} ms, stop and unload ${closed - saved} ms)")
        }
    }

    /** Writes the auto save (when it is on) on the core thread, as the app goes to the background. */
    fun saveAutoState() {
        val target = core
        val running = session
        val stateStore = store
        CoreThread.post { saveAutoState(target, running, stateStore) }
    }

    private fun saveAutoState(target: EmulatorCore?, running: EmulationSession?, stateStore: StateStore?) {
        if (target == null || running == null || stateStore == null) {
            return
        }
        if (!autoSaveEnabled()) {
            return
        }
        if (running.framesRun < MIN_FRAMES_FOR_AUTO_SAVE) {
            return
        }
        // Here, on the core thread, between frames
        val captured = running.runHere { target.saveState() to target.captureFrame() } ?: return
        val state = captured.first ?: return
        state.use { runCatching { stateStore.write(stateStore.slot(StateSlot.AUTO_SLOT), it, captured.second) } }
    }

    /** Runs [task] on the running game's core between frames, then redraws; nothing when no game runs. */
    private fun postAndRedraw(task: (EmulatorCore) -> Unit) {
        val target = core ?: return
        val running = session ?: return
        running.post { task(target) }
        running.requestRedraw()
    }

    /** [task] on the running game's core between frames, waited for; null when no game runs or it fails. */
    private suspend fun <T> callCore(what: String, task: (EmulatorCore) -> T): T? {
        val target = core ?: return null
        val running = session ?: return null
        return running.callSafely(what) { task(target) }
    }

    // A call that fails, or that the game closing beat, is an action that did not happen (a save
    // reported as failed), not an exception in the menu that asked for it
    private suspend fun <T> EmulationSession.callSafely(what: String, task: () -> T): T? = try {
        call(task)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what failed: ${e.message}", e)
        null
    }

    /** What a save state call gives back besides the state, which goes through the handoff. */
    private class Captured(val frame: CapturedFrame?)

    private companion object {
        const val TAG = "OmegaGame"
        const val MIN_FRAMES_FOR_AUTO_SAVE = 300L
    }
}
