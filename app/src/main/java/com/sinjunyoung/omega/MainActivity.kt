package com.sinjunyoung.omega

import android.os.Bundle
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sinjunyoung.omega.core.EmulatorButton
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.home.HomeSettings
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.GamepadMapper
import com.sinjunyoung.omega.library.RomClassifier
import com.sinjunyoung.omega.thumbnail.ThumbnailWorker
import com.sinjunyoung.omega.ui.OmegaApp
import com.sinjunyoung.omega.ui.theme.OmegaTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appContext = applicationContext
        RomClassifier.arcade = { GameDatabase.get(appContext).arcadeKind(it) }
        enableEdgeToEdge()
        val autoplay = if (savedInstanceState == null) intent.getStringExtra(EXTRA_AUTOPLAY) else null
        val addSource = if (savedInstanceState == null && BuildConfig.DEBUG) intent.getStringExtra(EXTRA_ADD_SOURCE) else null
        setContent {
            OmegaTheme {
                OmegaApp(autoplayRomName = autoplay, addSource = addSource)
            }
        }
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
        if (GamepadInput.suspended) {
            val remapped = when (GamepadMapper.buttonFor(event.keyCode)) {
                EmulatorButton.A, EmulatorButton.Start -> KeyEvent.KEYCODE_DPAD_CENTER
                EmulatorButton.B -> KeyEvent.KEYCODE_BACK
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
        GamepadInput.handleMotion(event) || super.dispatchGenericMotionEvent(event)

    companion object {
        const val EXTRA_AUTOPLAY = "omega.autoplay"
        const val EXTRA_ADD_SOURCE = "omega.addSource"
        private const val INPUT_TAG = "OmegaInput"
    }
}
