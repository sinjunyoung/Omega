package com.sinjunyoung.omega.ui.game

import android.app.Presentation
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

private const val TAG = "OmegaDualScreen"

class SecondaryScreenPresentation(
    context: Context,
    display: Display,
    private val holder: GameHolder,
) : Presentation(context, display) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val view = SurfaceView(context)
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(surfaceHolder: SurfaceHolder) = Unit

            override fun surfaceChanged(surfaceHolder: SurfaceHolder, format: Int, width: Int, height: Int) {
                holder.onSecondarySurfaceChanged(surfaceHolder.surface)
            }

            override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
                holder.onSecondarySurfaceChanged(null)
            }
        })
        view.setOnTouchListener { target, event ->
            val x = (event.x / target.width.coerceAtLeast(1)).coerceIn(0f, 1f)
            val y = (event.y / target.height.coerceAtLeast(1)).coerceIn(0f, 1f)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> holder.setSecondaryTouch(x, y, true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holder.setSecondaryTouch(x, y, false)
            }
            true
        }
        setContentView(view)
    }
}

fun secondaryDisplay(context: Context): Display? {
    val manager = context.getSystemService(DisplayManager::class.java) ?: return null
    return manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
        .firstOrNull {
            it.displayId != Display.DEFAULT_DISPLAY &&
                it.state == Display.STATE_ON &&
                (it.flags and Display.FLAG_PRIVATE) == 0
        }
}

@Composable
fun DualScreenEffect(enabled: Boolean, holder: GameHolder, onChanged: (Display?) -> Unit) {
    val context = LocalContext.current
    DisposableEffect(enabled, holder) {
        val manager = context.getSystemService(DisplayManager::class.java)
        var presentation: SecondaryScreenPresentation? = null

        fun close() {
            presentation?.let {
                runCatching { it.dismiss() }
                presentation = null
                holder.onSecondarySurfaceChanged(null)
                holder.useDualScreen(false)
                onChanged(null)
            }
        }

        fun update() {
            val display = if (enabled) secondaryDisplay(context) else null
            if (display == null) {
                close()
                return
            }
            if (presentation?.display?.displayId == display.displayId) {
                return
            }
            close()
            val created = SecondaryScreenPresentation(context, display, holder)
            val shown = runCatching { created.show() }.isSuccess
            Log.i(TAG, "Secondary display ${display.displayId} (${display.name}): shown=$shown")
            if (shown) {
                presentation = created
                holder.useDualScreen(true)
                onChanged(display)
            }
        }

        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = update()
            override fun onDisplayRemoved(displayId: Int) = update()
            override fun onDisplayChanged(displayId: Int) = update()
        }
        manager?.registerDisplayListener(listener, null)
        update()
        onDispose {
            manager?.unregisterDisplayListener(listener)
            close()
        }
    }
}
