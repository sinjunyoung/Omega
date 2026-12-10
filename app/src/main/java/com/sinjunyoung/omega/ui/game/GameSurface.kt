package com.sinjunyoung.omega.ui.game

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
