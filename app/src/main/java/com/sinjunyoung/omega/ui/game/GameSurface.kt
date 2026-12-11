package com.sinjunyoung.omega.ui.game

import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun GameSurface(holder: GameHolder, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            SurfaceView(context).apply {
                setOnTouchListener { view, event ->
                    val width = view.width.coerceAtLeast(1).toFloat()
                    val height = view.height.coerceAtLeast(1).toFloat()
                    val x = (event.x / width).coerceIn(0f, 1f)
                    val y = (event.y / height).coerceIn(0f, 1f)
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> holder.setTouch(x, y, true)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> holder.setTouch(x, y, false)
                    }
                    true
                }
                this.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(surfaceHolder: SurfaceHolder) = Unit

                    override fun surfaceChanged(surfaceHolder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        holder.onSurfaceChanged(surfaceHolder.surface, width, height)
                    }

                    override fun surfaceDestroyed(surfaceHolder: SurfaceHolder) {
                        holder.onSurfaceDestroyed()
                    }
                })
            }
        },
    )
}
