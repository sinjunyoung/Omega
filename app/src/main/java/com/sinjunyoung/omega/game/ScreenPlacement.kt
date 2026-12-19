package com.sinjunyoung.omega.game

import android.content.Context
import com.sinjunyoung.omega.core.GameSystem
import kotlin.math.abs

data class ScreenRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun offset(dx: Float, dy: Float): ScreenRect = ScreenRect(left + dx, top + dy, right + dx, bottom + dy)

    fun scaled(sx: Float, sy: Float): ScreenRect = ScreenRect(left * sx, top * sy, right * sx, bottom * sy)

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    /** Moved (not resized) as little as needed to lie inside 0..[areaWidth] x 0..[areaHeight]. */
    fun pushedInside(areaWidth: Float, areaHeight: Float): ScreenRect {
        val dx = when {
            left < 0f -> -left
            right > areaWidth -> areaWidth - right
            else -> 0f
        }
        val dy = when {
            top < 0f -> -top
            bottom > areaHeight -> areaHeight - bottom
            else -> 0f
        }
        return offset(dx, dy)
    }

    fun overlaps(other: ScreenRect, tolerance: Float): Boolean =
        left < other.right - tolerance && other.left < right - tolerance &&
            top < other.bottom - tolerance && other.top < bottom - tolerance

    companion object {
        fun centered(x: Float, y: Float, width: Float, height: Float): ScreenRect =
            ScreenRect(x - width / 2f, y - height / 2f, x + width / 2f, y + height / 2f)
    }
}

/** The move that brings the nearest of [edges] onto one of [targets], or 0 when none is closer than [within]. */
internal fun snapShift(edges: List<Float>, targets: List<Float>, within: Float): Float {
    var best = 0f
    var bestDistance = within
    for (edge in edges) {
        for (target in targets) {
            val distance = abs(target - edge)
            if (distance < bestDistance) {
                bestDistance = distance
                best = target - edge
            }
        }
    }
    return best
}

data class ScreenPlacement(val top: ScreenRect, val bottom: ScreenRect) {
    operator fun get(index: Int): ScreenRect = if (index == 0) top else bottom

    fun with(index: Int, rect: ScreenRect): ScreenPlacement = if (index == 0) copy(top = rect) else copy(bottom = rect)

    fun scaled(sx: Float, sy: Float): ScreenPlacement = ScreenPlacement(top.scaled(sx, sy), bottom.scaled(sx, sy))
}

class ScreenPlacementStore(context: Context) {
    private val preferences = context.getSharedPreferences("omega_screen_layout", Context.MODE_PRIVATE)

    fun load(system: GameSystem, landscape: Boolean): ScreenPlacement? {
        val values = preferences.getString(key(system, landscape), null)
            ?.split(',')
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 8 }
            ?: return null
        return ScreenPlacement(
            ScreenRect(values[0], values[1], values[2], values[3]),
            ScreenRect(values[4], values[5], values[6], values[7]),
        )
    }

    fun save(system: GameSystem, landscape: Boolean, placement: ScreenPlacement) {
        val value = listOf(placement.top, placement.bottom)
            .flatMap { listOf(it.left, it.top, it.right, it.bottom) }
            .joinToString(",")
        preferences.edit().putString(key(system, landscape), value).apply()
    }

    private fun key(system: GameSystem, landscape: Boolean): String = "${system.name}_${if (landscape) "landscape" else "portrait"}"
}
