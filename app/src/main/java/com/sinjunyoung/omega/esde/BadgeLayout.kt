package com.sinjunyoung.omega.esde

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

object BadgeSlots {
    val all = listOf("collection", "folder", "favorite", "completed", "kidgame", "broken", "controller", "altemulator", "manual")

    fun parse(value: String?): List<String> {
        value ?: return emptyList()
        val slots = value.lowercase().split(' ', '\t', '\r', '\n', ',').filter { it.isNotEmpty() }.toMutableList()
        if ("all" in slots) {
            for (badge in all) {
                if (badge !in slots) {
                    slots += badge
                }
            }
        }
        return slots.filter { it in all }
    }
}

data class FlexboxConfig(
    val size: Vec2,
    val rowDirection: Boolean = true,
    val alignment: HAlign = HAlign.LEFT,
    val lines: Int = 3,
    val itemsPerLine: Int = 4,
    val itemMargin: Vec2,
)

class FlexboxItem(val position: Vec2, val size: Vec2)

object Flexbox {
    fun margin(value: Vec2, screenWidth: Float, screenHeight: Float): Vec2 = Vec2(
        if (value.x == -1f) round(value.y * screenHeight) else round(value.x * screenWidth),
        if (value.y == -1f) round(value.x * screenWidth) else round(value.y * screenHeight),
    )

    fun layout(config: FlexboxConfig, slotCount: Int, visibleSizes: List<Vec2>, screenWidth: Float, screenHeight: Float): List<FlexboxItem> {
        val size = Vec2(config.size.x.coerceIn(screenWidth * 0.03f, screenWidth), config.size.y.coerceIn(screenHeight * 0.03f, screenHeight))
        val margin = Vec2(config.itemMargin.x.coerceIn(0f, size.x / 2f), config.itemMargin.y.coerceIn(0f, size.y / 2f))
        val itemsPerLine = if (config.itemsPerLine * config.lines < slotCount) slotCount else config.itemsPerLine
        val grid = if (config.rowDirection) Vec2(itemsPerLine.toFloat(), config.lines.toFloat()) else Vec2(config.lines.toFloat(), itemsPerLine.toFloat())
        var maxItemX = (size.x + margin.x - grid.x * margin.x) / grid.x
        val maxItemY = (size.y + margin.y - grid.y * margin.y) / grid.y
        val sizes = ArrayList<Vec2>(visibleSizes.size)
        var rowHeight = 0f
        for ((index, natural) in visibleSizes.withIndex()) {
            var diffX = natural.x / maxItemX
            var diffY = natural.y / maxItemY
            if (index == 0) {
                maxItemX = natural.x / max(diffX, diffY)
                diffX = natural.x / maxItemX
                diffY = natural.y / maxItemY
            }
            val factor = max(diffX, diffY)
            val sized = Vec2(natural.x / factor, natural.y / factor)
            sizes += sized
            if (sized.y > rowHeight) {
                rowHeight = sized.y
            }
        }
        val maxItem = Vec2(round(maxItemX), round(sizes.maxOfOrNull { it.y } ?: 0f))
        val alignRight = config.alignment == HAlign.RIGHT
        val alignRightComp = if (alignRight && config.rowDirection) round(size.x - (maxItem.x + margin.x) * grid.x + margin.x) else 0f
        val cells = ArrayList<Vec2>()
        if (config.rowDirection) {
            for (y in 0 until grid.y.toInt()) {
                for (x in 0 until grid.x.toInt()) {
                    cells += Vec2(x * (maxItem.x + margin.x) + alignRightComp, y * (rowHeight + margin.y))
                }
            }
        } else if (!alignRight) {
            for (x in 0 until grid.x.toInt()) {
                for (y in 0 until grid.y.toInt()) {
                    cells += Vec2(x * (maxItem.x + margin.x), y * (rowHeight + margin.y))
                }
            }
        } else {
            for (x in 0 until grid.x.toInt()) {
                for (y in 0 until grid.y.toInt()) {
                    cells += Vec2(size.x - x * (maxItem.x + margin.x) - maxItem.x, y * (rowHeight + margin.y))
                }
            }
        }
        val positions = ArrayList<Vec2>(sizes.size)
        var lastY = 0f
        var itemsOnLastRow = 0
        for ((pos, sized) in sizes.withIndex()) {
            if (pos >= cells.size) {
                break
            }
            if (config.rowDirection && pos > 0 && cells[pos - 1].y < cells[pos].y) {
                lastY = cells[pos].y
                itemsOnLastRow = 0
            }
            val verticalOffset = if (sized.y < maxItem.y) floor((maxItem.y - sized.y) / 2f) else 0f
            positions += Vec2(cells[pos].x, cells[pos].y + verticalOffset)
            itemsOnLastRow++
        }
        if (alignRight && config.rowDirection) {
            val offset = (grid.x - itemsOnLastRow) * (maxItem.x + margin.x)
            for (i in positions.indices) {
                if (cells[i].y == lastY) {
                    positions[i] = Vec2(positions[i].x + offset, positions[i].y)
                }
            }
        }
        val visible = positions.size
        if (visible > 0 && config.alignment == HAlign.CENTER) {
            if (config.rowDirection) {
                val gridX = grid.x.toInt()
                val fullRows = visible / gridX
                var offset = round((size.x - (maxItem.x + margin.x) * grid.x + margin.x) / 2f)
                if (fullRows == 0) {
                    val comp = gridX - visible
                    offset += maxItem.x * comp / 2f + margin.x / 2f * comp
                }
                var counter = 0
                for (i in positions.indices) {
                    positions[i] = Vec2(positions[i].x + offset, positions[i].y)
                    counter++
                    if (counter == fullRows * gridX) {
                        val comp = gridX - (visible - counter)
                        offset += maxItem.x * comp / 2f + margin.x / 2f * comp
                    }
                }
            } else {
                val gridY = grid.y.toInt()
                var columnCount = visible / gridY
                if (visible % gridY != 0) {
                    columnCount++
                }
                val offset = round((size.x - (maxItem.x + margin.x) * columnCount + margin.x) / 2f)
                for (i in positions.indices) {
                    positions[i] = Vec2(positions[i].x + offset, positions[i].y)
                }
            }
        }
        return positions.mapIndexed { index, position -> FlexboxItem(position, sizes[index]) }
    }
}
