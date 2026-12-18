package com.sinjunyoung.omega.ui.esde

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.TransitionAnimation
import kotlinx.coroutines.Job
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

/** The slide the camera is making between two views (never a startup slide: ES-DE applies no stationary rules there). */
internal class StageSlide(val from: StageView, val to: StageView)

/** Which stationary rule a view slide brings in: withinView for gamelist to gamelist, betweenViews for system to gamelist and back. */
enum class StageMove { NONE, WITHIN_VIEW, BETWEEN_VIEWS }

/**
 * What a view on the stage needs for its elements' `stationary` and `renderDuringTransitions` (GamelistView::render and
 * SystemView::renderElements): the slide being made, and where the camera has the view. Read in the draw or layer phase.
 */
class StagePlacement internal constructor(
    private val view: StageView,
    private val slide: () -> StageSlide?,
    private val camera: () -> Offset,
    private val screen: EsdeScreen,
) {
    val move: StageMove
        get() {
            val current = slide() ?: return StageMove.NONE
            return if (current.from.isSystem == current.to.isSystem) StageMove.WITHIN_VIEW else StageMove.BETWEEN_VIEWS
        }

    /** Whether [stationary] keeps an element on the screen during the slide being made. */
    fun holds(stationary: Stationary): Boolean = when (move) {
        StageMove.NONE -> false
        StageMove.WITHIN_VIEW -> stationary == Stationary.WITHIN_VIEW || stationary == Stationary.ALWAYS
        StageMove.BETWEEN_VIEWS -> stationary == Stationary.BETWEEN_VIEWS || stationary == Stationary.ALWAYS
    }

    /**
     * Whether an element held in place isn't drawn at all: GamelistView::render draws a gamelist's stationary elements only
     * for the system ViewController is on, so in a gamelist to gamelist slide the gamelist left drops them.
     */
    val dropsHeld: Boolean get() = move == StageMove.WITHIN_VIEW && slide()?.to?.key != view.key

    /** renderChildCondFunc: an element with renderDuringTransitions false isn't drawn while the camera slides between the system view and a gamelist. */
    fun hides(renderDuringTransitions: Boolean): Boolean = !renderDuringTransitions && move == StageMove.BETWEEN_VIEWS

    /** The parent transform that puts an element where it is on the screen rather than on the view (the identity transform in ES-DE). */
    val onScreen: Affine
        get() {
            val at = camera()
            return Affine.Identity.translate(-(view.column - at.x) * screen.width, -(view.row - at.y) * screen.height)
        }
}

/**
 * Changes when a screen drawn over the ES-DE home in the same window (updates, theme downloader) closes: the view shown
 * takes the focus back then, as it only asks for it when it's first shown.
 */
val LocalEsdeRefocus = staticCompositionLocalOf { 0 }

/** The placement of the view being drawn; null outside the stage (nothing is held then). */
val LocalStagePlacement = staticCompositionLocalOf<StagePlacement?> { null }

/** Whether [stationary] keeps an element on the screen now. */
fun StagePlacement?.holds(stationary: Stationary): Boolean = this != null && holds(stationary)

/** Whether an element isn't drawn now: held but dropped (the gamelist left), or hidden by renderDuringTransitions. */
fun StagePlacement?.skips(stationary: Stationary, renderDuringTransitions: Boolean): Boolean =
    this != null && ((dropsHeld && holds(stationary)) || hides(renderDuringTransitions))

/** The parent transform an element is drawn with: on the screen when held, else [view]. */
fun StagePlacement?.parentFor(stationary: Stationary, view: Affine): Affine = if (this != null && holds(stationary)) onScreen else view

/** Ends the transition being played at once (ViewController::cancelViewTransitions); set while one plays. */
private class TransitionEnd {
    var finish: (() -> Unit)? = null
}

/**
 * ViewController's camera over the stage: moving to [target] plays the theme's transition for that kind —
 * slide (MoveCameraAnimation: 400 ms, cubic ease out, both views shown), fade (120 ms to black, 200 ms black, 120 ms back)
 * or instant. A target with the key already shown replaces it without a transition (its data was reloaded); a null target
 * keeps what's shown (the next view is still loading). A button pressed or a touch during a slide or fade ends it at once,
 * as cancelViewTransitions does, before the view gets the input.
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
    var slide by remember { mutableStateOf<StageSlide?>(null) }
    // Where the camera is while no slide plays; null while [camera] is moving it. Set without suspending, so an input can
    // end a transition in the same frame it comes in.
    var resting by remember { mutableStateOf<Offset?>(null) }
    var fading by remember { mutableStateOf(false) }
    val camera = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val fade = remember { Animatable(0f) }
    val end = remember { TransitionEnd() }
    val currentOnShown by rememberUpdatedState(onShown)
    val cameraAt = { resting ?: camera.value }

    LaunchedEffect(target) {
        end.finish = null
        val to = target ?: return@LaunchedEffect
        val from = current
        if (from != null && from.key == to.key) {
            current = to
            return@LaunchedEffect
        }
        val position = Offset(to.column.toFloat(), to.row.toFloat())
        val animation = if (from == null && !startup) TransitionAnimation.INSTANT else animationFor(transitionKind(from, to))
        // A transition cut off by this one goes on from where the camera is shown.
        camera.snapTo(cameraAt())

        fun settle() {
            leaving = null
            slide = null
            current = to
            resting = position
            fading = false
        }

        val job = coroutineContext[Job]
        val finish = {
            job?.cancel()
            settle()
            end.finish = null
            currentOnShown()
        }
        when (animation) {
            TransitionAnimation.INSTANT -> settle()
            TransitionAnimation.SLIDE -> {
                end.finish = finish
                fading = false
                if (from == null) {
                    camera.snapTo(position + startupOffset(to))
                }
                leaving = from
                current = to
                slide = from?.let { StageSlide(it, to) }
                resting = null
                camera.animateTo(position, tween(400, easing = CubicOut))
                settle()
            }
            TransitionAnimation.FADE -> {
                end.finish = finish
                if (from == null) {
                    // The view starts away from the camera: black until the fade back.
                    fade.snapTo(1f)
                } else if (!fading) {
                    fade.snapTo(0f)
                }
                fading = true
                fade.animateTo(1f, tween(120 - (fade.value * 120).toInt(), easing = LinearEasing))
                leaving = null
                slide = null
                current = to
                resting = position
                delay(200)
                fade.animateTo(0f, tween(120, easing = LinearEasing))
                fading = false
            }
        }
        end.finish = null
        currentOnShown()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key !in volumeKeys) {
                    end.finish?.invoke()
                }
                false
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    end.finish?.invoke()
                }
            },
    ) {
        // ViewController::render: the system view first, then the gamelist left, then the one moved to on top (so its
        // stationary elements are drawn over everything).
        val shown = listOfNotNull(leaving, current).sortedBy { !it.isSystem }
        if (shown.isEmpty()) {
            placeholder()
        }
        for (view in shown) {
            key(view.key) {
                val placement = remember(view.key, view.column, view.row, screen) {
                    StagePlacement(view, { slide }, cameraAt, screen)
                }
                Box(
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val at = cameraAt()
                        translationX = (view.column - at.x) * screen.width
                        translationY = (view.row - at.y) * screen.height
                    },
                ) {
                    CompositionLocalProvider(LocalStagePlacement provides placement) {
                        content(view)
                    }
                }
            }
        }
        if (fading && fade.value > 0f) {
            Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.background(Color.Black))
        }
    }
}

/** Volume keys go to the system; they don't end a transition. */
private val volumeKeys = setOf(Key.VolumeUp, Key.VolumeDown, Key.VolumeMute)
