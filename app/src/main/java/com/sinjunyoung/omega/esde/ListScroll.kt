package com.sinjunyoung.omega.esde

import kotlin.math.abs

object ListScroll {
    data class Step(val cursor: Int, val stop: Boolean)

    fun step(cursor: Int, amount: Int, size: Int, tier: Int, columns: Int = 0, rows: Int = 0): Step {
        if (amount == 0 || size < 2) {
            return Step(cursor, true)
        }
        if (columns > 1 && amount == -columns && cursor < columns) {
            return Step(cursor, true)
        }
        if (columns != 0 && amount == columns) {
            val blocked = size - cursor <= size % columns ||
                (columns != 1 && cursor >= columns * rows - columns && size - cursor <= columns && size % columns == 0) ||
                size < columns
            if (blocked) {
                return Step(cursor, true)
            }
        }
        var target = cursor + amount
        if (tier > 0 || abs(amount) > 1) {
            if (target < 0) {
                return Step(0, true)
            }
            if (target >= size) {
                return Step(size - 1, true)
            }
        } else {
            target = Math.floorMod(target, size)
        }
        return Step(target, false)
    }
}

object TextScroll {
    fun loop(delayTime: Float, scrollTime: Float, currentTime: Float, scrollLength: Float): Float = when {
        currentTime < delayTime -> 0f
        currentTime < delayTime + scrollTime -> scrollLength * ((currentTime - delayTime) / scrollTime)
        else -> scrollLength
    }

    fun offsets(timeMs: Float, textWidth: Float, boxWidth: Float, speed: Float, speedMultiplier: Float, gap: Float, delay: Float): Pair<Float, Float> {
        if (textWidth <= boxWidth || speed <= 0f) {
            return 0f to 0f
        }
        val returnLength = speed * gap / speedMultiplier
        val scrollTime = textWidth * 1000f / speed
        val returnTime = returnLength * 1000f / speed
        val maxTime = delay + scrollTime + returnTime
        val time = if (maxTime > 0f) timeMs % maxTime else 0f
        val first = loop(delay, scrollTime + returnTime, time, textWidth + returnLength)
        val second = if (first > textWidth - (boxWidth - returnLength)) first - (textWidth + returnLength) else 0f
        return first to second
    }
}
