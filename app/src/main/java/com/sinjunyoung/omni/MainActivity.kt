package com.sinjunyoung.omni

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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

    companion object {
        const val EXTRA_AUTOPLAY = "omni.autoplay"
    }
}
