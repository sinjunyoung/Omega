package com.sinjunyoung.omega.ui.esde

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.GridLayout
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.SelectorLayer
import com.sinjunyoung.omega.esde.TextListConfig
import com.sinjunyoung.omega.esde.VAlign
import com.sinjunyoung.omega.esde.Vec2
import kotlin.math.floor

class GridVisual(val image: CarouselImage?, val text: TextBox?)

/** A bitmap for a selector or background image: rasterized at its own size when tiled, else at the size it is drawn. */
class SizedBitmap(val bitmap: ImageBitmap, val tile: Boolean)

object TextListRenderer {
    fun origin(config: TextListConfig): Affine =
        EsdeTransforms.component(Affine.Identity, config.pos, config.size, config.origin, 1f, 0f, Vec2(0.5f, 0.5f))

    /** The width the entry takes: long names are cut to the list width (scrolled when selected, or ending in an ellipsis). */
    fun entryWidth(config: TextListConfig, layout: TextLayoutResult): Float = minOf(layout.size.width.toFloat(), config.textWidth)

    fun DrawScope.drawTextList(
        config: TextListConfig,
        count: Int,
        cursor: Int,
        entry: (Int) -> TextLayoutResult,
        selector: SizedBitmap?,
        marquee: Pair<Float, Float>,
        opacity: Float,
    ) {
        if (count == 0 || opacity <= 0f) {
            return
        }
        val base = origin(config)
        val start = config.startEntry(cursor, count)
        val cutoff = minOf(count, start + config.screenCount())
        val entrySize = config.entrySize
        if (start < cutoff) {
            val selectorAffine = base.translate(config.selectorHorizontalOffset, (cursor - start) * entrySize + config.selectorVerticalOffset)
            val selectorSize = Vec2(config.selectorWidth, config.selectorHeight)
            if (selector != null) {
                esdeImage(
                    selectorAffine,
                    selector.bitmap,
                    ImageFrame(selectorSize),
                    ImagePaint(config.selectorColor, config.selectorColorEnd, config.selectorGradientHorizontal, opacity = opacity),
                    selector.tile,
                )
            } else {
                esdeRect(selectorAffine, selectorSize, config.selectorColor, config.selectorColorEnd, config.selectorGradientHorizontal, alpha = opacity)
            }
        }
        val clipLeft = base.tx + config.clipLeft()
        clipRect(clipLeft, base.ty, clipLeft + config.clipWidth(), base.ty + config.size.y) {
            for (index in start until cutoff) {
                val layout = entry(index)
                val selected = index == cursor
                val width = entryWidth(config, layout)
                val x = Affine.round(base.tx + config.entryX(width))
                val y = Affine.round(base.ty + (index - start) * entrySize)
                val background = if (selected) config.selectedBackgroundColor else 0L
                if ((background and 0xFF) != 0L) {
                    drawRoundRect(
                        color = esdeColor(background),
                        topLeft = Offset(x + config.selectorHorizontalOffset - config.selectedBackgroundMargins.x, y + config.selectorVerticalOffset),
                        size = Size(width + config.selectedBackgroundMargins.x + config.selectedBackgroundMargins.y, config.selectorHeight),
                        cornerRadius = CornerRadius(config.selectedBackgroundCornerRadius, config.selectedBackgroundCornerRadius),
                        alpha = opacity,
                    )
                }
                val color = esdeColor(if (selected) config.selectedColor else config.primaryColor)
                val textY = y + (config.textHeight - layout.size.height) / 2f
                clipRect(x, y, x + width, y + config.textHeight) {
                    if (selected && config.horizontalScrolling) {
                        drawText(layout, color = color, topLeft = Offset(x - marquee.first, textY), alpha = opacity * color.alpha)
                        if (marquee.second < 0f) {
                            drawText(layout, color = color, topLeft = Offset(x - marquee.second, textY), alpha = opacity * color.alpha)
                        }
                    } else {
                        drawText(layout, color = color, topLeft = Offset(x, textY), alpha = opacity * color.alpha)
                    }
                }
            }
        }
    }

    fun hitTest(config: TextListConfig, count: Int, cursor: Int, x: Float, y: Float): Int? {
        if (count == 0) {
            return null
        }
        val base = origin(config)
        val localX = x - base.tx
        val localY = y - base.ty
        if (localX < 0f || localX > config.size.x || localY < 0f || localY > config.size.y) {
            return null
        }
        val start = config.startEntry(cursor, count)
        val index = start + floor(localY / config.entrySize).toInt()
        return index.takeIf { it < minOf(count, start + config.screenCount()) }
    }
}

object GridRenderer {
    fun origin(layout: GridLayout): Affine {
        val config = layout.config
        return EsdeTransforms.component(Affine.Identity, config.pos, config.size, config.origin, 1f, 0f, Vec2(0.5f, 0.5f))
    }

    fun DrawScope.drawGrid(
        layout: GridLayout,
        cursor: Int,
        lastCursor: Int,
        scrollPos: Float,
        transition: Float,
        animating: Boolean,
        visual: (Int) -> GridVisual,
        background: SizedBitmap?,
        selector: SizedBitmap?,
        opacity: Float,
    ) {
        val count = layout.count
        if (count == 0 || opacity <= 0f) {
            return
        }
        val config = layout.config
        val base = origin(layout)
        val range = layout.renderRange(scrollPos, animating)
        val order = ArrayList<Int>()
        for (index in range) {
            if (index != cursor && index != lastCursor) {
                order += index
            }
        }
        if (lastCursor in range) {
            order += lastCursor
        }
        if (lastCursor != cursor) {
            order += cursor
        }
        val scrolled = base.translate(0f, -layout.rowOffset(scrollPos))
        clipRect(base.tx, base.ty, base.tx + config.size.x, base.ty + layout.clipHeight()) {
            for (index in order) {
                var scale = 1f
                var itemOpacity = config.unfocusedItemOpacity
                var saturation = if (config.hasUnfocusedItemSaturation) config.unfocusedItemSaturation else config.imageSaturation
                var dimming = config.unfocusedItemDimming
                val selected = index == cursor
                if (selected) {
                    scale = mix(1f, config.itemScale, transition)
                    itemOpacity = mix(config.unfocusedItemOpacity, 1f, transition)
                    if (config.hasUnfocusedItemSaturation) {
                        saturation = mix(config.unfocusedItemSaturation, config.imageSaturation, transition)
                    }
                    dimming = mix(config.unfocusedItemDimming, 1f, transition)
                } else if (index == lastCursor) {
                    scale = mix(config.itemScale, 1f, transition)
                    itemOpacity = mix(1f, config.unfocusedItemOpacity, transition)
                    if (config.hasUnfocusedItemSaturation) {
                        saturation = mix(config.imageSaturation, config.unfocusedItemSaturation, transition)
                    }
                    dimming = mix(1f, config.unfocusedItemDimming, transition)
                }
                itemOpacity *= opacity
                val center = layout.center(index)
                val origin = if (config.scaleInwards && scale != 1f) layout.inwardsOrigin(index) else Vec2(0.5f, 0.5f)

                if (selected && config.selectorLayer == SelectorLayer.BOTTOM) {
                    drawSelector(layout, scrolled, center, origin, scale, selector, itemOpacity)
                }
                val backgroundPos = layout.offsetPos(center, origin, scale, config.backgroundRelativeScale)
                val backgroundAffine = scrolled.translate(backgroundPos.x, backgroundPos.y).scale(scale)
                val backgroundSize = config.itemSize * config.backgroundRelativeScale
                if (background != null) {
                    esdeImage(
                        backgroundAffine,
                        background.bitmap,
                        ImageFrame(backgroundSize),
                        ImagePaint(
                            color = if (config.hasBackgroundColor) config.backgroundColor else 0xFFFFFFFF,
                            colorEnd = if (config.hasBackgroundColor) config.backgroundColorEnd else 0xFFFFFFFF,
                            gradientHorizontal = config.backgroundGradientHorizontal,
                            opacity = itemOpacity,
                            saturation = if (config.hasUnfocusedItemSaturation) saturation else 1f,
                            dimming = dimming,
                            cornerRadius = config.backgroundCornerRadius,
                        ),
                        background.tile,
                    )
                } else if (config.hasBackgroundColor) {
                    esdeRect(
                        backgroundAffine,
                        backgroundSize,
                        config.backgroundColor,
                        config.backgroundColorEnd,
                        config.backgroundGradientHorizontal,
                        config.backgroundCornerRadius,
                        itemOpacity,
                    )
                }
                if (selected && config.selectorLayer == SelectorLayer.MIDDLE) {
                    drawSelector(layout, scrolled, center, origin, scale, selector, itemOpacity)
                }

                val item = visual(index)
                val image = item.image
                if (image != null) {
                    val boxPos = layout.offsetPos(center, origin, scale, config.imageRelativeScale)
                    val box = config.imageSize
                    val affine = scrolled
                        .translate(boxPos.x + box.x * scale / 2f, boxPos.y + box.y * scale / 2f)
                        .scale(scale)
                        .translate(-image.frame.size.x / 2f, -image.frame.size.y / 2f)
                    val useSelected = selected && config.hasImageSelectedColor
                    esdeImage(
                        affine,
                        image.bitmap,
                        image.frame,
                        ImagePaint(
                            color = if (useSelected) config.imageSelectedColor else config.imageColor,
                            colorEnd = if (useSelected) config.imageSelectedColorEnd else config.imageColorEnd,
                            gradientHorizontal = if (useSelected) config.imageSelectedGradientHorizontal else config.imageGradientHorizontal,
                            opacity = itemOpacity,
                            saturation = saturation,
                            brightness = config.imageBrightness,
                            dimming = if (config.unfocusedItemDimming != 1f) dimming else 1f,
                            cornerRadius = config.imageCornerRadius,
                            linear = config.linearInterpolation,
                        ),
                    )
                } else {
                    val text = item.text
                    if (text != null) {
                        val boxPos = layout.offsetPos(center, origin, scale, config.textRelativeScale)
                        val useSelected = selected && config.hasTextSelectedColor
                        esdeText(
                            scrolled.translate(boxPos.x, boxPos.y).scale(scale),
                            text.layout,
                            text.size,
                            VAlign.CENTER,
                            if (useSelected) config.textSelectedColor else config.textColor,
                            if (useSelected) config.textSelectedBackgroundColor else config.textBackgroundColor,
                            Vec2.Zero,
                            config.textBackgroundCornerRadius,
                            itemOpacity,
                            if (config.unfocusedItemDimming != 1f) dimming else 1f,
                        )
                    }
                }
                if (selected && config.selectorLayer == SelectorLayer.TOP) {
                    drawSelector(layout, scrolled, center, origin, scale, selector, itemOpacity)
                }
            }
        }
    }

    private fun DrawScope.drawSelector(layout: GridLayout, scrolled: Affine, center: Vec2, origin: Vec2, scale: Float, selector: SizedBitmap?, opacity: Float) {
        val config = layout.config
        if (selector == null && !config.hasSelectorColor) {
            return
        }
        val pos = layout.offsetPos(center, origin, scale, config.selectorRelativeScale)
        val affine = scrolled.translate(Affine.round(pos.x), Affine.round(pos.y)).scale(scale)
        val size = config.itemSize * config.selectorRelativeScale
        if (selector != null) {
            esdeImage(
                affine,
                selector.bitmap,
                ImageFrame(size),
                ImagePaint(
                    color = if (config.hasSelectorColor) config.selectorColor else 0xFFFFFFFF,
                    colorEnd = if (config.hasSelectorColor) config.selectorColorEnd else 0xFFFFFFFF,
                    gradientHorizontal = config.selectorGradientHorizontal,
                    opacity = opacity,
                    cornerRadius = config.selectorCornerRadius,
                ),
                selector.tile,
            )
        } else {
            esdeRect(affine, size, config.selectorColor, config.selectorColorEnd, config.selectorGradientHorizontal, config.selectorCornerRadius, opacity)
        }
    }

    fun hitTest(layout: GridLayout, scrollPos: Float, x: Float, y: Float): Int? {
        val config = layout.config
        val base = origin(layout)
        if (x < base.tx || x > base.tx + config.size.x || y < base.ty || y > base.ty + layout.clipHeight()) {
            return null
        }
        val localX = x - base.tx
        val localY = y - base.ty + layout.rowOffset(scrollPos)
        for (index in layout.renderRange(scrollPos, false)) {
            val center = layout.center(index)
            if (localX in center.x - config.itemSize.x / 2f..center.x + config.itemSize.x / 2f &&
                localY in center.y - config.itemSize.y / 2f..center.y + config.itemSize.y / 2f
            ) {
                return index
            }
        }
        return null
    }

    private fun mix(start: Float, end: Float, t: Float): Float = start + (end - start) * t
}

/** Draws [node] laid out as [box], in [parent], with an extra [opacity] (the gamelist's slots fade while scrolling) and [dimming]. */
fun DrawScope.drawTextBox(node: TextNode, box: TextBox, opacity: Float, parent: Affine = Affine.Identity, dimming: Float = 1f) {
    val transform = EsdeTransforms.component(parent, node.pos, box.size, node.origin, 1f, node.rotation, node.rotationOrigin)
    esdeText(
        transform,
        box.layout,
        box.size,
        node.verticalAlignment,
        node.color,
        node.backgroundColor,
        node.backgroundMargins,
        node.backgroundCornerRadius,
        node.opacity * opacity,
        dimming,
    )
}
