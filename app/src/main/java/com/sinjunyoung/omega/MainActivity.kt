package com.sinjunyoung.omega

import com.sinjunyoung.omega.net.NetFds
import android.os.Bundle
import android.system.Os
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.video.VideoSetting
import com.sinjunyoung.omega.video.VideoSettingsStore
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.gpu.GpuDrivers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.home.HomeSettings
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.InputCapture
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.library.RomClassifier
import com.sinjunyoung.omega.storage.FileLog
import com.sinjunyoung.omega.thumbnail.ThumbnailWorker
import com.sinjunyoung.omega.ui.OmegaApp
import com.sinjunyoung.omega.ui.theme.OmegaTheme
import com.sinjunyoung.omega.ui.theme.ThemeSettings

class MainActivity : ComponentActivity() {
    private var autoplayDone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        FileLog.start(appContext)
        NetFds.init(appContext)
        runCatching { Os.setenv("TMPDIR", cacheDir.absolutePath, true) }
        RomClassifier.arcade = { GameDatabase.get(appContext).arcadeKind(it) }
        RomClassifier.romset = { GameDatabase.get(appContext).romsetSystem(it) }
        enableEdgeToEdge()
        autoplayDone = savedInstanceState?.getBoolean(KEY_AUTOPLAY_DONE) == true
        val autoplay = if (autoplayDone) null else intent.getStringExtra(EXTRA_AUTOPLAY)
        val launchPath = if (autoplayDone) null else intent.getStringExtra(EXTRA_LAUNCH_PATH)
        Log.i(APP_TAG, "onCreate restored=${savedInstanceState != null} autoplay=$autoplay")
        val addSource = if (savedInstanceState == null && BuildConfig.DEBUG) intent.getStringExtra(EXTRA_ADD_SOURCE) else null
        val debugShader = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_SHADER) else null
        // Smoke test: the autoplay game started, run a moment and closed this many times in one process
        val cycles = if (autoplay != null && BuildConfig.DEBUG) intent.getIntExtra(EXTRA_CYCLES, 0) else 0
        if (savedInstanceState == null && BuildConfig.DEBUG && intent.hasExtra(EXTRA_DUAL_SCREEN)) {
            VideoSettingsStore(this).set(SettingScope.Platform(GameSystem.NDS), VideoSetting.DualScreen, intent.getBooleanExtra(EXTRA_DUAL_SCREEN, false))
        }
        if (savedInstanceState == null && BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_GPU_TEST, false)) {
            lifecycleScope.launch { testGpuDrivers() }
        }
        ThemeSettings.load(this)
        setContent {
            OmegaTheme {
                OmegaApp(autoplayRomName = autoplay, launchPath = launchPath, addSource = addSource, debugShader = debugShader, cycles = cycles, onAutoplayDone = { autoplayDone = true })
            }
        }
    }

    private suspend fun testGpuDrivers() {
        val drivers = GpuDrivers(this)
        try {
            val remote = withContext(Dispatchers.IO) { drivers.remote() }
            Log.i(GPU_TAG, "test list ${remote.size}: ${remote.take(4).joinToString { it.name }}")
            val target = remote.firstOrNull { it.name.contains("turnip", ignoreCase = true) } ?: remote.first()
            val driver = drivers.download(target) {}
            Log.i(GPU_TAG, "test installed ${driver.name} ${driver.libraryName}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(GPU_TAG, "test failed", e)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTOPLAY_DONE, autoplayDone)
    }

    override fun onStart() {
        super.onStart()
        ThumbnailWorker.cancel(this)
    }

    override fun onStop() {
        super.onStop()
        ThumbnailWorker.schedule(this, HomeSettings(this).thumbnailsOnMobile)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (InputCapture.handleKey(event)) {
            return true
        }
        if (GamepadInput.suspended) {
            val controls = GamepadInput.controlsForKey(event.keyCode)
            val remapped = when {
                InputControl.A in controls || InputControl.Start in controls -> KeyEvent.KEYCODE_DPAD_CENTER
                InputControl.B in controls -> KeyEvent.KEYCODE_BACK
                else -> null
            }
            if (remapped != null) {
                return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, remapped, event.repeatCount, event.metaState, event.deviceId, 0, event.flags, InputDevice.SOURCE_KEYBOARD))
            }
        }
        val handled = GamepadInput.handleKey(event)
        Log.d(INPUT_TAG, "key code=${event.keyCode} action=${event.action} source=0x${Integer.toHexString(event.source)} handled=$handled")
        return handled || super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        InputCapture.handleMotion(event) || GamepadInput.handleMotion(event) || super.dispatchGenericMotionEvent(event)

    companion object {
        const val EXTRA_AUTOPLAY = "omega.autoplay"
        // A ROM's full path, opened right away: the game asked for when the app was restarted
        // because the previous core did not finish closing (RestartActivity)
        const val EXTRA_LAUNCH_PATH = "omega.launchPath"
        const val EXTRA_ADD_SOURCE = "omega.addSource"
        const val EXTRA_SHADER = "omega.shader"
        const val EXTRA_GPU_TEST = "omega.gpuTest"
        const val EXTRA_DUAL_SCREEN = "omega.dualScreen"
        const val EXTRA_CYCLES = "omega.cycles"
        private const val GPU_TAG = "OmegaGpu"
        private const val INPUT_TAG = "OmegaInput"
        private const val APP_TAG = "OmegaGame"
        private const val KEY_AUTOPLAY_DONE = "omega.autoplayDone"
    }
}
