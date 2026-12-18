package com.sinjunyoung.omega.esde

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class CarouselItem(
    val index: Int,
    val distance: Float,
    val scale: Float,
    val opacity: Float,
    val saturation: Float,
    val dimming: Float,
    val transform: Affine,
)

object CarouselLayout {
    fun carouselTransform(config: CarouselConfig, parent: Affine = Affine.Identity): Affine =
        parent.translate(config.pos.x, config.pos.y).translate(-config.origin.x * config.size.x, -config.origin.y * config.size.y)

    fun items(config: CarouselConfig, camOffset: Float, numEntries: Int, positiveDirection: Boolean, parent: Affine = Affine.Identity): List<CarouselItem> {
        if (numEntries == 0) {
            return emptyList()
        }
        val carouselTrans = carouselTransform(config, parent)
        val size = config.size
        val itemSize = config.itemSize
        val type = config.type
        val isWheel = config.isWheel
        var spacingX = 0f
        var spacingY = 0f
        var xOff = 0f
        var yOff = 0f
        val scaleSize = if (type == CarouselType.HORIZONTAL_WHEEL) itemSize.y * config.itemScale - itemSize.y else itemSize.x * config.itemScale - itemSize.x

        if (isWheel) {
            if (type == CarouselType.HORIZONTAL_WHEEL) {
                xOff = size.x / 2f - itemSize.y / 2f
                when (config.wheelVerticalAlignment) {
                    VAlign.CENTER -> {
                        yOff = size.y / 2f + itemSize.x / 2f
                        if (config.itemVerticalAlignment == VAlign.TOP) yOff -= scaleSize / 2f
                        else if (config.itemVerticalAlignment == VAlign.BOTTOM) yOff += scaleSize / 2f
                    }
                    VAlign.TOP -> {
                        yOff = itemSize.x - (itemSize.x - itemSize.y) / 2f
                        if (config.itemVerticalAlignment == VAlign.CENTER) yOff += scaleSize / 2f
                        else if (config.itemVerticalAlignment == VAlign.BOTTOM) yOff += scaleSize
                    }
                    VAlign.BOTTOM -> {
                        yOff = size.y + (itemSize.x - itemSize.y) / 2f
                        if (config.itemVerticalAlignment == VAlign.CENTER) yOff -= scaleSize / 2f
                        else if (config.itemVerticalAlignment == VAlign.TOP) yOff -= scaleSize
                    }
                }
            } else {
                xOff = (size.x - itemSize.x) / 2f
                yOff = (size.y - itemSize.y) / 2f
                when (config.wheelHorizontalAlignment) {
                    HAlign.RIGHT -> {
                        xOff += size.x / 2f
                        xOff -= when (config.itemHorizontalAlignment) {
                            HAlign.LEFT -> itemSize.x / 2f + scaleSize
                            HAlign.RIGHT -> itemSize.x / 2f
                            HAlign.CENTER -> itemSize.x / 2f + scaleSize / 2f
                        }
                    }
                    HAlign.LEFT -> {
                        xOff -= size.x / 2f
                        xOff += when (config.itemHorizontalAlignment) {
                            HAlign.LEFT -> itemSize.x / 2f
                            HAlign.RIGHT -> itemSize.x / 2f + scaleSize
                            HAlign.CENTER -> itemSize.x / 2f + scaleSize / 2f
                        }
                    }
                    HAlign.CENTER -> {
                        if (config.itemHorizontalAlignment == HAlign.RIGHT) xOff += scaleSize / 2f
                        else if (config.itemHorizontalAlignment == HAlign.LEFT) xOff -= scaleSize / 2f
                    }
                }
            }
        } else if (type == CarouselType.VERTICAL) {
            spacingY = (size.y - itemSize.y * config.maxItemCount) / config.maxItemCount + itemSize.y
            yOff = (size.y - itemSize.y) / 2f - camOffset * spacingY
            xOff = when (config.itemHorizontalAlignment) {
                HAlign.LEFT -> 0f
                HAlign.RIGHT -> size.x - itemSize.x
                HAlign.CENTER -> (size.x - itemSize.x) / 2f
            }
        } else {
            spacingX = (size.x - itemSize.x * config.maxItemCount) / config.maxItemCount + itemSize.x
            xOff = (size.x - itemSize.x) / 2f - camOffset * spacingX
            yOff = when (config.itemVerticalAlignment) {
                VAlign.TOP -> 0f
                VAlign.BOTTOM -> size.y - itemSize.y - (if (config.reflections) itemSize.y * config.itemScale else 0f)
                VAlign.CENTER -> (size.y - itemSize.y * (if (config.reflections) 2f else 1f)) / 2f
            }
        }

        xOff += size.x * config.horizontalOffset
        yOff += size.y * config.verticalOffset

        val center = if (positiveDirection) floor(camOffset).toInt() else ceil(camOffset).toInt()
        var centerOffset = 0
        val itemInclusion: Int
        var itemInclusionBefore = 0
        var itemInclusionAfter: Int

        if (!isWheel) {
            itemInclusion = ceil(config.maxItemCount / 2f).toInt() + 1
            itemInclusionAfter = 2
            if (type == CarouselType.HORIZONTAL && config.horizontalOffset != 0f) {
                centerOffset = ceil(size.x * abs(config.horizontalOffset) / min(itemSize.x, spacingX)).toInt()
                if (config.horizontalOffset < 0f) itemInclusionAfter += centerOffset else itemInclusionBefore += centerOffset
                if (config.horizontalOffset > 0f) centerOffset = -centerOffset
            } else if (type == CarouselType.VERTICAL && config.verticalOffset != 0f) {
                centerOffset = ceil(size.y * abs(config.verticalOffset) / min(itemSize.y, spacingY)).toInt()
                if (config.verticalOffset < 0f) itemInclusionAfter += centerOffset else itemInclusionBefore += centerOffset
                if (config.verticalOffset > 0f) centerOffset = -centerOffset
            }
        } else {
            itemInclusion = 1
            itemInclusionBefore = config.itemsBeforeCenter - 1
            itemInclusionAfter = config.itemsAfterCenter
        }

        val singleEntry = numEntries == 1
        val renderItems = ArrayList<CarouselItem>()

        var i = center - itemInclusion - itemInclusionBefore
        while (i < center + itemInclusion + itemInclusionAfter) {
            var index = i
            while (index < 0) index += numEntries
            while (index >= numEntries) index -= numEntries

            var distance = i - camOffset
            if (singleEntry) distance = 0f

            var scale: Float
            if (config.itemScale >= 1f) {
                scale = 1f + (config.itemScale - 1f) * (1f - abs(distance))
                scale = min(config.itemScale, max(1f, scale))
                if (!isWheel) {
                    if (config.itemLinearScale.x != 0f && distance < 0) scale -= distance * config.itemLinearScale.x
                    if (config.itemLinearScale.y != 0f && distance > 0) scale -= -distance * config.itemLinearScale.y
                }
                scale /= config.itemScale
            } else {
                scale = 1f + (1f - config.itemScale) * (abs(distance) - 1f)
                scale = max(config.itemScale, min(1f, scale))
                if (!isWheel) {
                    if (config.itemLinearScale.x != 0f && distance < 0) scale -= distance * config.itemLinearScale.x
                    if (config.itemLinearScale.y != 0f && distance > 0) scale -= -distance * config.itemLinearScale.y
                }
            }
            if (scale < 0f) scale = 0f

            var marginX = 0f
            var marginY = 0f
            if (config.selectedItemMargins != Vec2.Zero) {
                if (i < camOffset) {
                    if (type == CarouselType.HORIZONTAL) marginX = -config.selectedItemMargins.x else marginY = -config.selectedItemMargins.x
                } else if (i > camOffset) {
                    if (type == CarouselType.HORIZONTAL) marginX = config.selectedItemMargins.y else marginY = config.selectedItemMargins.y
                }
                if (abs(distance) < 1f) {
                    marginX *= abs(distance)
                    marginY *= abs(distance)
                }
            }

            var itemHorizontalOffset = 0f
            var itemVerticalOffset = 0f
            if ((config.selectedItemOffset.x != 0f || config.selectedItemOffset.y != 0f) && abs(distance) < 1f) {
                itemHorizontalOffset = (1f - abs(distance)) * config.selectedItemOffset.x
                itemVerticalOffset = (1f - abs(distance)) * config.selectedItemOffset.y
            }

            var itemTrans = if (singleEntry) {
                carouselTrans.translate(xOff + itemHorizontalOffset, yOff + itemVerticalOffset)
            } else {
                var linearX = 0f
                var linearY = 0f
                if (!isWheel && (config.itemLinearSpacing.x != 0f || config.itemLinearSpacing.y != 0f)) {
                    val absDistance = abs(distance)
                    if (absDistance > 0f) {
                        val direction = if (distance > 0f) 1f else -1f
                        val increasing = if (distance > 0f) config.itemLinearSpacing.y > 0f else config.itemLinearSpacing.x > 0f
                        val spacingScale = if (distance > 0f) abs(config.itemLinearSpacing.y) else abs(config.itemLinearSpacing.x)
                        val multiplier = if (increasing) absDistance * (absDistance + 1f) * 0.5f else -(absDistance * absDistance)
                        if (type == CarouselType.HORIZONTAL) linearX = direction * multiplier * (spacingX * spacingScale)
                        else linearY = direction * multiplier * (spacingY * spacingScale)
                    }
                }
                carouselTrans.translate(
                    i * spacingX + xOff + linearX + itemHorizontalOffset + marginX,
                    i * spacingY + yOff + linearY + itemVerticalOffset + marginY,
                )
            }

            if (type == CarouselType.HORIZONTAL_WHEEL) {
                itemTrans = itemTrans.rotate(-90f)
            }

            val opacity = when {
                distance == 0f || config.unfocusedItemOpacity == 1f -> 1f
                abs(distance) >= 1f -> config.unfocusedItemOpacity
                else -> {
                    val maxDiff = 1f - config.unfocusedItemOpacity
                    config.unfocusedItemOpacity + (maxDiff - maxDiff * abs(distance))
                }
            }
            val saturation = when {
                !config.hasUnfocusedItemSaturation -> 0f
                distance == 0f -> config.imageSaturation
                abs(distance) >= 1f -> config.unfocusedItemSaturation
                else -> {
                    val maxDiff = config.imageSaturation - config.unfocusedItemSaturation
                    config.unfocusedItemSaturation + (maxDiff - maxDiff * abs(distance))
                }
            }
            val dimming = when {
                distance == 0f || config.unfocusedItemDimming == 1f -> 1f
                abs(distance) >= 1f -> config.unfocusedItemDimming
                else -> {
                    val maxDiff = 1f - config.unfocusedItemDimming
                    config.unfocusedItemDimming + (maxDiff - maxDiff * abs(distance))
                }
            }

            renderItems += CarouselItem(index, distance, scale, opacity, saturation, dimming, itemTrans)
            if (singleEntry) break
            i++
        }

        val sorted = sort(renderItems, config, centerOffset, isWheel, positiveDirection)
        return sorted.map { finalTransform(it, config) }
    }

    private fun sort(items: List<CarouselItem>, config: CarouselConfig, centerOffset: Int, isWheel: Boolean, positiveDirection: Boolean): List<CarouselItem> {
        if (items.size == 1) {
            return items
        }
        val belowCenter = ((items.size - centerOffset - 1) / 2)
        if (!isWheel && config.itemStacking != ItemStacking.CENTERED) {
            return when (config.itemStacking) {
                ItemStacking.ASCENDING -> items
                ItemStacking.ASCENDING_RAISED -> items.filterIndexed { index, _ -> index != belowCenter } + items[belowCenter]
                ItemStacking.DESCENDING -> items.reversed()
                ItemStacking.DESCENDING_RAISED -> items.reversed().filter { it !== items[belowCenter] } + items[belowCenter]
                ItemStacking.CENTERED -> items
            }
        }
        val result = ArrayList<CarouselItem>()
        var zeroDistanceEntry = 0
        for (index in 0 until belowCenter) {
            result += items[index]
        }
        for (index in items.size - 1 downTo belowCenter) {
            val rounded = if (positiveDirection) ceil(items[index].distance) else floor(items[index].distance)
            if (isWheel && rounded == 0f) {
                zeroDistanceEntry = index
                continue
            }
            result += items[index]
        }
        if (isWheel) {
            result += items[zeroDistanceEntry]
        }
        return result
    }

    private fun finalTransform(item: CarouselItem, config: CarouselConfig): CarouselItem {
        val itemSize = config.itemSize
        var trans = item.transform
        if (config.isWheel) {
            val xOffTrans = -config.itemRotationOrigin.x * itemSize.x
            val yOffTrans = if (config.itemAxisHorizontal) 0f else -config.itemRotationOrigin.y * itemSize.y
            val positionCalc = trans.translate(-xOffTrans, -yOffTrans)
                .rotate(config.itemRotation * item.distance)
                .translate(xOffTrans, yOffTrans)
            if (config.itemAxisHorizontal) {
                trans = trans.withTranslation(positionCalc.tx, positionCalc.ty)
                if (config.type == CarouselType.HORIZONTAL_WHEEL) {
                    trans = rotateAroundCenter(trans, itemSize, 90f)
                }
            } else if (config.type == CarouselType.HORIZONTAL_WHEEL) {
                trans = rotateAroundCenter(positionCalc, itemSize, 90f)
            } else {
                trans = positionCalc
            }
        } else if (config.itemAxisRotation != 0f) {
            trans = rotateAroundCenter(trans, itemSize, config.itemAxisRotation)
        }
        return item.copy(transform = trans)
    }

    private fun rotateAroundCenter(trans: Affine, itemSize: Vec2, degrees: Float): Affine {
        val x = -(itemSize.x / 2f)
        val y = -(itemSize.y / 2f)
        return trans.translate(-x, -y).rotate(degrees).translate(x, y)
    }

    fun shortestTarget(start: Float, cursor: Int, count: Int, velocity: Int, previousVelocity: Int, jump: Boolean = false): Float {
        val posMax = count.toFloat()
        val target = cursor.toFloat()
        var startPos = start
        var endPos = target
        if (previousVelocity > 0 && velocity == 0 && start > posMax - 1f) {
            startPos = 0f
        }
        if (!jump) {
            val dist = abs(endPos - startPos)
            if (abs(target + posMax - startPos - velocity) < dist) endPos = target + posMax
            if (abs(target - posMax - startPos - velocity) < dist) endPos = target - posMax
        }
        val changedDirection = previousVelocity != 0 && previousVelocity != velocity
        if (!changedDirection && velocity > 0 && endPos < startPos) endPos += posMax
        if (!changedDirection && velocity < 0 && endPos > startPos) endPos -= posMax
        return endPos
    }

    fun animationTime(start: Float, end: Float, velocity: Int, baseTime: Float = 400f, minTime: Float = 200f): Int {
        var timeDiff = 1f
        if (velocity == 1) timeDiff = end - start else if (velocity == -1) timeDiff = start - end
        var time = baseTime
        if (timeDiff != 1f) {
            time = abs(timeDiff * 1.5f * baseTime).coerceIn(minTime, baseTime)
        }
        return time.roundToInt()
    }

    fun ease(t: Float): Float = 1f - (1f - t) * (1f - t)

    fun wrap(value: Float, count: Int): Float {
        var f = value
        val posMax = count.toFloat()
        if (f < 0) f += posMax
        if (f >= posMax) f -= posMax
        return f
    }
}
