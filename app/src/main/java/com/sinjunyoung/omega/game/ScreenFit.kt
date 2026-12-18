package com.sinjunyoung.omega.game

import android.content.Context
import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.scope.SettingScope

/**
 * How a single-screen platform is drawn on the display.
 * Two-screen platforms (NDS, 3DS) use [DsLayout] instead.
 */
enum class ScreenFit(@StringRes val labelRes: Int) {
    /** Keep the original aspect ratio and show the whole picture. */
    Original(R.string.game_fit_original),

    /** Stretch width and height independently so the picture fills the display. */
    Stretch(R.string.game_fit_stretch),

    /** A size and position chosen by the player; width and height can differ from the original. */
    Custom(R.string.game_fit_custom),
}

/**
 * The rectangle used by [ScreenFit.Custom], as fractions (0..1) of the display, kept per orientation.
 * A game without its own rectangle uses its platform's, then the one for everything.
 */
class SingleScreenPlacementStore(context: Context) {
    private val preferences = context.getSharedPreferences("omega_single_screen", Context.MODE_PRIVATE)

    fun own(scope: SettingScope, landscape: Boolean): ScreenRect? {
        val values = preferences.getString(key(scope, landscape), null)
            ?.split(',')
            ?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == 4 }
            ?: return null
        val rect = ScreenRect(values[0], values[1], values[2], values[3])
        return rect.takeIf { it.left >= 0f && it.top >= 0f && it.right <= 1f && it.bottom <= 1f && it.width > 0f && it.height > 0f }
    }

    fun resolve(scope: SettingScope, landscape: Boolean): ScreenRect? =
        chainOf(scope).firstNotNullOfOrNull { own(it, landscape) }

    fun save(scope: SettingScope, landscape: Boolean, rect: ScreenRect) {
        preferences.edit().putString(key(scope, landscape), listOf(rect.left, rect.top, rect.right, rect.bottom).joinToString(",")).apply()
    }

    private fun chainOf(scope: SettingScope): List<SettingScope> = when (scope) {
        SettingScope.Global -> listOf(SettingScope.Global)
        is SettingScope.Platform -> listOf(scope, SettingScope.Global)
        is SettingScope.Game -> listOf(scope, SettingScope.Platform(scope.system), SettingScope.Global)
    }

    private fun key(scope: SettingScope, landscape: Boolean): String = "${scope.storageKey}:${if (landscape) "landscape" else "portrait"}"
}

/**
 * Geometry of the one rectangle edited for [ScreenFit.Custom]. Sizes are in pixels of the display;
 * [aspect] is the original width / height of the picture.
 */
class SingleScreenGeometry(
    val width: Float,
    val height: Float,
    private val aspect: Float,
    val snapDistance: Float = 0f,
) {
    private val minSize = minOf(width, height) / 6f

    /** The whole picture, original ratio, as large as fits and centered. */
    fun defaultRect(): ScreenRect {
        val rectWidth = minOf(width, height * aspect)
        return ScreenRect.centered(width / 2f, height / 2f, rectWidth, rectWidth / aspect)
    }

    fun normalize(rect: ScreenRect): ScreenRect = rect.scaled(1f / width, 1f / height)

    /** A stored rectangle in pixels of the current display, or the default when there is none. */
    fun fit(normalized: ScreenRect?): ScreenRect {
        if (normalized == null || width <= 0f || height <= 0f) {
            return defaultRect()
        }
        val pixels = normalized.scaled(width, height)
        val rectWidth = pixels.width.coerceIn(minSize, width)
        val rectHeight = pixels.height.coerceIn(minSize, height)
        return clamp(ScreenRect.centered(pixels.centerX, pixels.centerY, rectWidth, rectHeight))
    }

    fun move(rect: ScreenRect, dx: Float, dy: Float, snap: Boolean): ScreenRect {
        var moved = clamp(rect.offset(dx, dy))
        if (snap && snapDistance > 0f) {
            val sx = snapOffset(listOf(moved.left, moved.centerX, moved.right), listOf(0f, width / 2f, width))
            val sy = snapOffset(listOf(moved.top, moved.centerY, moved.bottom), listOf(0f, height / 2f, height))
            moved = clamp(moved.offset(sx, sy))
        }
        return moved
    }

    /** Scales around the center keeping the current ratio. */
    fun scale(rect: ScreenRect, factor: Float): ScreenRect {
        val lowest = maxOf(minSize / rect.width, minSize / rect.height)
        val highest = minOf(width / rect.width, height / rect.height)
        val applied = factor.coerceIn(minOf(lowest, highest), highest)
        return clamp(ScreenRect.centered(rect.centerX, rect.centerY, rect.width * applied, rect.height * applied))
    }

    /**
     * Drags one corner (0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right) to ([x], [y]) while the
     * opposite corner stays. Width and height change independently unless [lockRatio] is set.
     */
    fun dragCorner(rect: ScreenRect, corner: Int, x: Float, y: Float, lockRatio: Boolean): ScreenRect {
        val anchorX = if (corner == 0 || corner == 2) rect.right else rect.left
        val anchorY = if (corner == 0 || corner == 1) rect.bottom else rect.top
        val towardRight = x >= anchorX
        val towardDown = y >= anchorY
        val availableWidth = if (towardRight) width - anchorX else anchorX
        val availableHeight = if (towardDown) height - anchorY else anchorY
        var newWidth = abs(x - anchorX).coerceAtLeast(minSize)
        var newHeight = abs(y - anchorY).coerceAtLeast(minSize)
        if (lockRatio) {
            val ratio = rect.width / rect.height
            if (newWidth / ratio > newHeight) newHeight = newWidth / ratio else newWidth = newHeight * ratio
            val shrink = minOf(1f, availableWidth / newWidth, availableHeight / newHeight)
            newWidth *= shrink
            newHeight *= shrink
        } else {
            newWidth = newWidth.coerceAtMost(availableWidth)
            newHeight = newHeight.coerceAtMost(availableHeight)
        }
        val left = if (towardRight) anchorX else anchorX - newWidth
        val top = if (towardDown) anchorY else anchorY - newHeight
        return ScreenRect(left, top, left + newWidth, top + newHeight)
    }

    private fun clamp(rect: ScreenRect): ScreenRect {
        val dx = when {
            rect.left < 0f -> -rect.left
            rect.right > width -> width - rect.right
            else -> 0f
        }
        val dy = when {
            rect.top < 0f -> -rect.top
            rect.bottom > height -> height - rect.bottom
            else -> 0f
        }
        return rect.offset(dx, dy)
    }

    private fun snapOffset(edges: List<Float>, targets: List<Float>): Float {
        var best = 0f
        var bestDistance = snapDistance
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

    private fun abs(value: Float): Float = if (value < 0f) -value else value
}
