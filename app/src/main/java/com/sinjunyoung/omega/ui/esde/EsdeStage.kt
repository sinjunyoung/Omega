package com.sinjunyoung.omega.ui.esde

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import com.sinjunyoung.omega.esde.TransitionAnimation
import kotlinx.coroutines.delay

/**
 * A view on ViewController's stage: the system view on row 1, gamelists on row 2, each at a column (the system it shows;
 * Omega counts columns by the quick system selects instead of by system index, so a wrap from the last system to the first
 * is still one column over, as ES-DE's wrapped views are).
 */
class StageView(val key: String, val column: Int, val row: Int, val gamelist: GamelistViewData?) {
    val isSystem: Boolean get() = row == SYSTEM_ROW

    companion object {
        const val SYSTEM_ROW = 1
        const val GAMELIST_ROW = 2
    }
}

/** MoveCameraAnimation's curve: (t - 1)^3 + 1. */
private val CubicOut = Easing { t ->
    val u = t - 1f
    u * u * u + 1f
}

/** ES-DE's six transition kinds, as theme capabilities name them. */
fun transitionKind(from: StageView?, to: StageView): String = when {
    from == null -> if (to.isSystem) "startupToSystem" else "startupToGamelist"
    from.isSystem && !to.isSystem -> "systemToGamelist"
    !from.isSystem && to.isSystem -> "gamelistToSystem"
    from.isSystem -> "systemToSystem"
    else -> "gamelistToGamelist"
}

/**
 * ViewController's camera over the stage: moving to [target] plays the theme's transition for that kind —
 * slide (MoveCameraAnimation: 400 ms, cubic ease out, both views shown), fade (120 ms to black, 200 ms black, 120 ms back)
 * or instant. A target with the key already shown replaces it without a transition (its data was reloaded); a null target
 * keeps what's shown (the next view is still loading).
 */
@Composable
fun EsdeStage(
    target: StageView?,
    screen: EsdeScreen,
    animationFor: (String) -> TransitionAnimation,
    /** The camera offset, in views, a startup slide starts from. */
    startupOffset: (StageView) -> Offset,
    /** False when coming back to a view that was already shown (from a game): no startup transition then. */
    startup: Boolean,
    onShown: () -> Unit,
    placeholder: @Composable () -> Unit,
    content: @Composable (StageView) -> Unit,
) {
    var current by remember { mutableStateOf<StageView?>(null) }
    var leaving by remember { mutableStateOf<StageView?>(null) }
    val camera = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val fade = remember { Animatable(0f) }

    LaunchedEffect(target) {
        val to = target ?: return@LaunchedEffect
        val from = current
        if (from != null && from.key == to.key) {
            current = to
            return@LaunchedEffect
        }
        val position = Offset(to.column.toFloat(), to.row.toFloat())
        val animation = if (from == null && !startup) TransitionAnimation.INSTANT else animationFor(transitionKind(from, to))
        when (animation) {
            TransitionAnimation.INSTANT -> {
                leaving = null
                current = to
                camera.snapTo(position)
                fade.snapTo(0f)
            }
            TransitionAnimation.SLIDE -> {
                fade.snapTo(0f)
                if (from == null) {
                    camera.snapTo(position + startupOffset(to))
                }
                leaving = from
                current = to
                camera.animateTo(position, tween(400, easing = CubicOut))
                leaving = null
            }
            TransitionAnimation.FADE -> {
                if (from == null) {
                    // The view starts away from the camera: black until the fade back.
                    fade.snapTo(1f)
                } else {
                    fade.animateTo(1f, tween(120 - (fade.value * 120).toInt(), easing = LinearEasing))
                }
                leaving = null
                current = to
                camera.snapTo(position)
                delay(200)
                fade.animateTo(0f, tween(120, easing = LinearEasing))
            }
        }
        onShown()
    }

    Box(modifier = Modifier.fillMaxSize().clipToBounds()) {
        val shown = listOfNotNull(leaving, current)
        if (shown.isEmpty()) {
            placeholder()
        }
        for (view in shown) {
            key(view.key) {
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        translationX = (view.column - camera.value.x) * screen.width
                        translationY = (view.row - camera.value.y) * screen.height
                    },
                ) {
                    content(view)
                }
            }
        }
        if (fade.value > 0f) {
            Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(Color.Black))
        }
    }
}
