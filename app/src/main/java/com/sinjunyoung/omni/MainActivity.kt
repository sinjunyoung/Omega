package com.sinjunyoung.omni

import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.sinjunyoung.omni.input.GamepadInput
import com.sinjunyoung.omni.ui.OmniApp
import com.sinjunyoung.omni.ui.theme.OmniTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val autoplay = if (savedInstanceState == null) intent.getStringExtra(EXTRA_AUTOPLAY) else null
        setContent {
            OmniTheme {
                OmniApp(autoplayRomName = autoplay)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val handled = GamepadInput.handleKey(event)
        Log.d(INPUT_TAG, "key code=${event.keyCode} action=${event.action} source=0x${Integer.toHexString(event.source)} handled=$handled")
        return handled || super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        GamepadInput.handleMotion(event) || super.dispatchGenericMotionEvent(event)

    companion object {
        const val EXTRA_AUTOPLAY = "omni.autoplay"
        private const val INPUT_TAG = "OmniInput"
    }
}
