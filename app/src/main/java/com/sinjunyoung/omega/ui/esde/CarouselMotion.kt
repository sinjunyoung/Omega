package com.sinjunyoung.omega.ui.esde

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.ScrollRepeater
import com.sinjunyoung.omega.esde.TransitionAnimation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class CarouselMotion(
    private val scope: CoroutineScope,
    private val count: Int,
    private val instantItems: Boolean,
    private val transition: TransitionAnimation,
    fastScrolling: Boolean,
    private val onCursor: (Int) -> Unit = {},
    /** IList::onScroll — every cursor move the user makes; true while a held key is past the first tier or a drag runs. */
    private val onScroll: (scrolling: Boolean) -> Unit = {},
) {
    var cursor by mutableIntStateOf(0)
        private set
    var entryCam by mutableFloatStateOf(0f)
        private set
    var viewCam by mutableFloatStateOf(0f)
        private set
    var fade by mutableFloatStateOf(0f)
        private set
    var animating by mutableStateOf(false)
        private set
    var positiveDirection = false
        private set

    private var previousVelocity = 0
    private var animation: Job? = null
    private var repeatJob: Job? = null
    private val repeater = ScrollRepeater(if (fastScrolling) ScrollRepeater.Medium else ScrollRepeater.Slow)

    /** True while a held key has reached the fast tier; the gamelist hides the game details then, as ES-DE does. */
    var scrolling by mutableStateOf(false)
        private set

    fun press(velocity: Int) {
        if (count == 0) {
            return
        }
        repeater.start(velocity)
        step(velocity)
        repeatJob?.cancel()
        repeatJob = scope.launch {
            var last = withFrameMillis { it }
            while (isActive && repeater.velocity != 0) {
                val now = withFrameMillis { it }
                val steps = repeater.update((now - last).toInt(), count)
                last = now
                repeat(steps) { step(repeater.velocity) }
                scrolling = repeater.isScrolling
            }
            scrolling = false
        }
    }

    fun release() {
        repeater.stop()
        repeatJob?.cancel()
        repeatJob = null
        scrolling = false
    }

    fun step(velocity: Int) {
        if (count == 0) {
            return
        }
        val target = Math.floorMod(cursor + velocity, count)
        goTo(target, velocity)
    }

    fun jumpTo(target: Int) {
        if (count == 0 || target == cursor) {
            return
        }
        goTo(target, 0)
    }

    /** Follows a touch drag; [sound] is false for placing the cursor when the view opens, which ES-DE's setCursor keeps quiet. */
    fun drag(cam: Float, sound: Boolean = true) {
        animation?.cancel()
        release()
        val wrapped = CarouselLayout.wrap(cam, count)
        entryCam = wrapped
        viewCam = if (transition == TransitionAnimation.SLIDE) wrapped else CarouselLayout.wrap(cam.roundToInt().toFloat(), count)
        fade = 0f
        animating = false
        val nearest = Math.floorMod(cam.roundToInt(), count)
        if (nearest != cursor) {
            cursor = nearest
            if (sound) {
                onScroll(true)
            }
            onCursor(nearest)
        }
        previousVelocity = 0
        positiveDirection = false
    }

    fun settle(target: Int) {
        goTo(Math.floorMod(target, count), 0, force = true)
    }

    private fun goTo(target: Int, velocity: Int, force: Boolean = false) {
        if (!force && target == cursor && velocity == 0) {
            return
        }
        if (target != cursor) {
            cursor = target
            onScroll(repeater.isScrolling)
            onCursor(target)
        }
        val entryStart = entryCam
        val entryEnd = CarouselLayout.shortestTarget(entryStart, target, count, velocity, previousVelocity)
        val viewStart = viewCam
        val viewEnd = CarouselLayout.shortestTarget(viewStart, target, count, velocity, previousVelocity)
        if (velocity != 0) {
            previousVelocity = velocity
        }
        positiveDirection = entryStart > entryEnd
        val entryTime = CarouselLayout.animationTime(entryStart, entryEnd, velocity)
        val viewTime = when (transition) {
            TransitionAnimation.FADE -> (CarouselLayout.animationTime(viewStart, viewEnd, velocity) * 1.3f).roundToInt()
            else -> CarouselLayout.animationTime(viewStart, viewEnd, velocity)
        }
        val fadeStart = fade
        animation?.cancel()
        animation = scope.launch {
            animating = true
            val start = withFrameMillis { it }
            while (isActive) {
                val elapsed = (withFrameMillis { it } - start).toFloat()
                val entryT = if (instantItems) 1f else (elapsed / entryTime).coerceIn(0f, 1f)
                val viewT = (elapsed / viewTime).coerceIn(0f, 1f)
                entryCam = CarouselLayout.wrap(lerp(entryStart, entryEnd, CarouselLayout.ease(entryT)), count)
                when (transition) {
                    TransitionAnimation.SLIDE -> viewCam = CarouselLayout.wrap(lerp(viewStart, viewEnd, CarouselLayout.ease(viewT)), count)
                    TransitionAnimation.INSTANT -> viewCam = CarouselLayout.wrap(viewEnd, count)
                    TransitionAnimation.FADE -> {
                        fade = when {
                            viewT < 0.3f -> (viewT / 0.2f + fadeStart).coerceIn(0f, 1f)
                            viewT < 0.7f -> 1f
                            else -> 1f - ((viewT - 0.6f) / 0.3f).coerceIn(0f, 1f)
                        }
                        if (viewT > 0.5f) {
                            viewCam = CarouselLayout.wrap(viewEnd, count)
                        }
                    }
                }
                if (entryT >= 1f && viewT >= 1f) {
                    break
                }
            }
            fade = 0f
            animating = false
        }
    }

    private fun lerp(start: Float, end: Float, t: Float): Float = end * t + start * (1f - t)
}
