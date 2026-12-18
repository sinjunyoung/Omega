package com.sinjunyoung.omega.ui.esde

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.GridLayout
import com.sinjunyoung.omega.esde.ListScroll
import com.sinjunyoung.omega.esde.ScrollRepeater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Cursor movement of the textlist and the grid: ES-DE's IList scrolling (single steps wrap, held keys and jumps stop at the
 * ends) and, for the grid, GridComponent's row scroll and item scale animation.
 */
class ListMotion(
    private val scope: CoroutineScope,
    private val count: Int,
    initial: Int,
    private val tiers: List<ScrollRepeater.Tier>,
    private val grid: GridLayout?,
    private val onCursor: (Int) -> Unit,
    /** IList::onScroll — every cursor move the user makes; true while a held key is past the first tier or a drag or fling runs. */
    private val onScroll: (scrolling: Boolean) -> Unit = {},
) {
    private val columns = grid?.columns ?: 0
    private val rows = grid?.rows ?: 0

    var cursor by mutableIntStateOf(initial.coerceIn(0, maxOf(0, count - 1)))
        private set
    var lastCursor by mutableIntStateOf(cursor)
        private set

    /** True while a held key has reached the fast tier or a fling runs; ES-DE hides the game details then. */
    var scrolling by mutableStateOf(false)
        private set
    var scrollPos by mutableFloatStateOf(grid?.endRow(cursor) ?: 0f)
        private set
    var transition by mutableFloatStateOf(1f)
        private set
    var animating by mutableStateOf(false)
        private set

    private val repeater = ScrollRepeater(tiers)
    private var repeatJob: Job? = null
    private var animation: Job? = null
    private var flingJob: Job? = null

    fun press(amount: Int) {
        if (count == 0) {
            return
        }
        flingJob?.cancel()
        repeatJob?.cancel()
        repeater.start(amount)
        if (!move(amount, 0)) {
            repeater.stop()
            return
        }
        repeatJob = scope.launch {
            var last = withFrameMillis { it }
            while (isActive && repeater.velocity != 0) {
                val now = withFrameMillis { it }
                val steps = repeater.update((now - last).toInt(), count)
                last = now
                for (step in 0 until steps) {
                    if (!move(repeater.velocity, repeater.tier)) {
                        repeater.stop()
                        break
                    }
                }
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

    fun jumpTo(target: Int) {
        if (count == 0) {
            return
        }
        release()
        flingJob?.cancel()
        moveCursor(target.coerceIn(0, count - 1), scrolling = false)
    }

    /** Touch dragging: the list follows the finger [units] entries (textlist) or rows (grid) from where the drag began. */
    fun dragTo(startCursor: Int, units: Float) {
        if (count == 0) {
            return
        }
        release()
        flingJob?.cancel()
        val step = if (grid != null) columns else 1
        moveCursor((startCursor + units.roundToInt() * step).coerceIn(0, count - 1), scrolling = true)
    }

    /** Keeps moving after a fling at [velocity] units per second, slowing down; the details stay hidden until it stops. */
    fun fling(startCursor: Int, units: Float, velocity: Float) {
        flingJob?.cancel()
        if (abs(velocity) < 2f) {
            dragTo(startCursor, units)
            return
        }
        flingJob = scope.launch {
            scrolling = true
            var position = units
            var speed = velocity
            var last = withFrameMillis { it }
            try {
                while (isActive && abs(speed) > 1.5f) {
                    val now = withFrameMillis { it }
                    val delta = (now - last) / 1000f
                    last = now
                    position += speed * delta
                    speed *= Math.pow(0.04, delta.toDouble()).toFloat()
                    val step = if (grid != null) columns else 1
                    val target = (startCursor + position.roundToInt() * step).coerceIn(0, count - 1)
                    if (target == 0 || target == count - 1) {
                        moveCursor(target, scrolling = true)
                        break
                    }
                    moveCursor(target, scrolling = true)
                }
            } finally {
                scrolling = false
            }
        }
    }

    private fun move(amount: Int, tier: Int): Boolean {
        val step = ListScroll.step(cursor, amount, count, tier, columns, rows)
        moveCursor(step.cursor, scrolling = tier > 0)
        return !step.stop
    }

    private fun moveCursor(target: Int, scrolling: Boolean) {
        if (target == cursor) {
            return
        }
        lastCursor = cursor
        cursor = target
        onScroll(scrolling)
        onCursor(target)
        val layout = grid ?: return
        val startRow = scrollPos
        val endRow = layout.endRow(target)
        val instantRows = layout.config.instantRowTransitions
        val instantItems = layout.config.instantItemTransitions
        animation?.cancel()
        animation = scope.launch {
            animating = true
            val start = withFrameMillis { it }
            while (isActive) {
                val elapsed = (withFrameMillis { it } - start).toFloat()
                val t = CarouselLayout.ease((elapsed / GRID_ANIMATION_MS).coerceIn(0f, 1f))
                scrollPos = if (instantRows) endRow else endRow * t + startRow * (1f - t)
                transition = if (instantItems) 1f else t
                if (elapsed >= GRID_ANIMATION_MS) {
                    break
                }
            }
            scrollPos = endRow
            transition = 1f
            animating = false
        }
    }

    private companion object {
        const val GRID_ANIMATION_MS = 250f
    }
}
