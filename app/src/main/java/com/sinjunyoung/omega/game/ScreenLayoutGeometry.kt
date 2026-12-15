package com.sinjunyoung.omega.game

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class ScreenLayoutGeometry(
    val width: Float,
    val height: Float,
    private val aspects: FloatArray,
    private val nativeWidths: FloatArray = floatArrayOf(0f, 0f),
    val snapDistance: Float = 0f,
) {
    private val minHeight = min(width, height) / 6f

    fun defaultPlacement(): ScreenPlacement {
        val screenHeight = minOf(height / 2f, width / aspects[0], width / aspects[1])
        val middle = height / 2f
        return ScreenPlacement(
            ScreenRect.centered(width / 2f, middle - screenHeight / 2f, screenHeight * aspects[0], screenHeight),
            ScreenRect.centered(width / 2f, middle + screenHeight / 2f, screenHeight * aspects[1], screenHeight),
        )
    }

    fun normalize(placement: ScreenPlacement): ScreenPlacement = placement.scaled(1f / width, 1f / height)

    fun fit(normalized: ScreenPlacement?): ScreenPlacement {
        if (normalized == null || width <= 0f || height <= 0f) {
            return defaultPlacement()
        }
        val pixels = normalized.scaled(width, height)
        val top = clampToBounds(sized(0, pixels.top.centerX, pixels.top.centerY, pixels.top.width)) ?: return defaultPlacement()
        val stored = sized(1, pixels.bottom.centerX, pixels.bottom.centerY, pixels.bottom.width)
        clampToBounds(stored)?.takeIf { !it.overlaps(top, FIT_TOLERANCE) }?.let { return ScreenPlacement(top, it) }
        val placed = ScreenPlacement(top, stored)
        val bottom = resolve(1, stored, placed) ?: return defaultPlacement()
        return placed.with(1, bottom)
    }

    fun move(placement: ScreenPlacement, index: Int, intended: ScreenRect, snap: Boolean): ScreenPlacement {
        val snapped = if (snap) snapPosition(index, intended, placement) else intended
        val rect = resolve(index, snapped, placement) ?: resolve(index, intended, placement) ?: return placement
        return placement.with(index, rect)
    }

    fun scale(placement: ScreenPlacement, index: Int, targetWidth: Float, snap: Boolean): ScreenPlacement {
        val current = placement[index]
        val aspect = aspects[index]
        val maxWidth = min(width, height * aspect)
        val minWidth = min(minHeight * aspect, maxWidth)
        var target = targetWidth.coerceIn(minWidth, maxWidth)
        if (snap) {
            target = snapWidth(index, target)
        }
        if (abs(target - current.width) < 0.01f) {
            return placement
        }
        resolve(index, sized(index, current.centerX, current.centerY, target), placement)?.let {
            return placement.with(index, it)
        }
        if (target < current.width) {
            return placement
        }
        var low = current.width
        var high = target
        var best: ScreenRect? = null
        repeat(SEARCH_STEPS) {
            val middle = (low + high) / 2f
            val rect = resolve(index, sized(index, current.centerX, current.centerY, middle), placement)
            if (rect != null) {
                low = middle
                best = rect
            } else {
                high = middle
            }
        }
        return best?.let { placement.with(index, it) } ?: placement
    }

    fun scaleOf(index: Int, rect: ScreenRect): Float = if (nativeWidths[index] > 0f) rect.width / nativeWidths[index] else 0f

    private fun sized(index: Int, centerX: Float, centerY: Float, rectWidth: Float): ScreenRect =
        ScreenRect.centered(centerX, centerY, rectWidth, rectWidth / aspects[index])

    private fun clampToBounds(rect: ScreenRect): ScreenRect? {
        if (rect.width > width + TOLERANCE || rect.height > height + TOLERANCE) {
            return null
        }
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

    private fun inBounds(rect: ScreenRect): Boolean =
        rect.left >= -TOLERANCE && rect.top >= -TOLERANCE && rect.right <= width + TOLERANCE && rect.bottom <= height + TOLERANCE

    private fun resolve(index: Int, candidate: ScreenRect, placement: ScreenPlacement): ScreenRect? {
        val other = placement[1 - index]
        val rect = clampToBounds(candidate) ?: return null
        if (!rect.overlaps(other, TOLERANCE)) {
            return rect
        }
        return listOf(
            rect.offset(other.left - rect.right, 0f),
            rect.offset(other.right - rect.left, 0f),
            rect.offset(0f, other.top - rect.bottom),
            rect.offset(0f, other.bottom - rect.top),
        )
            .mapNotNull { clampToBounds(it) }
            .filter { inBounds(it) && !it.overlaps(other, TOLERANCE) }
            .minByOrNull { abs(it.centerX - candidate.centerX) + abs(it.centerY - candidate.centerY) }
    }

    private fun snapPosition(index: Int, rect: ScreenRect, placement: ScreenPlacement): ScreenRect {
        val other = placement[1 - index]
        val dx = snapOffset(
            listOf(rect.left, rect.centerX, rect.right),
            listOf(0f, width / 2f, width, other.left, other.centerX, other.right),
        )
        val dy = snapOffset(
            listOf(rect.top, rect.centerY, rect.bottom),
            listOf(0f, height / 2f, height, other.top, other.centerY, other.bottom),
        )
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

    private fun snapWidth(index: Int, target: Float): Float {
        val native = nativeWidths[index]
        if (native <= 0f) {
            return target
        }
        val multiple = (target / native).roundToInt()
        if (multiple < 1) {
            return target
        }
        val snapped = multiple * native
        return if (abs(snapped - target) < snapDistance && snapped <= min(width, height * aspects[index])) snapped else target
    }

    private companion object {
        const val TOLERANCE = 0.5f
        const val FIT_TOLERANCE = 2f
        const val SEARCH_STEPS = 20
    }
}
