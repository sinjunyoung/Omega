package com.sinjunyoung.omega.ui.esde

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.CarouselItem
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.CarouselType
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.VAlign
import com.sinjunyoung.omega.esde.Vec2
import kotlin.math.abs

class CarouselVisual(val image: CarouselImage?, val text: TextBox?)

object CarouselRenderer {
    fun itemOrigin(config: CarouselConfig): Vec2 {
        val x = when (config.itemHorizontalAlignment) {
            HAlign.LEFT -> 0f
            HAlign.RIGHT -> 1f
            HAlign.CENTER -> 0.5f
        }
        val y = when (config.itemVerticalAlignment) {
            VAlign.TOP -> 0f
            VAlign.BOTTOM -> 1f
            VAlign.CENTER -> 0.5f
        }
        return Vec2(x, y)
    }

    fun itemSize(config: CarouselConfig, visual: CarouselVisual): Vec2 = visual.image?.frame?.size ?: config.scaledItemSize

    fun componentTransform(config: CarouselConfig, item: CarouselItem, visual: CarouselVisual): Affine {
        val origin = itemOrigin(config)
        var pos = Vec2(Affine.round(config.itemSize.x * origin.x), Affine.round(config.itemSize.y * origin.y))
        if (config.itemDiagonalOffset != 0f) {
            pos = if (config.type == CarouselType.HORIZONTAL) {
                Vec2(pos.x, pos.y - config.itemDiagonalOffset * item.distance)
            } else {
                Vec2(pos.x - config.itemDiagonalOffset * item.distance, pos.y)
            }
        }
        return EsdeTransforms.component(item.transform, pos, itemSize(config, visual), origin, item.scale, 0f, Vec2(0.5f, 0.5f))
    }

    fun DrawScope.drawCarousel(config: CarouselConfig, visuals: List<CarouselVisual>, items: List<CarouselItem>, cursor: Int, parent: Affine) {
        val carouselTrans = CarouselLayout.carouselTransform(config, parent)
        val left = carouselTrans.tx.coerceIn(0f, size.width)
        val top = carouselTrans.ty.coerceIn(0f, size.height)
        val right = (carouselTrans.tx + config.size.x).coerceIn(0f, size.width)
        val bottom = (carouselTrans.ty + config.size.y).coerceIn(0f, size.height)
        if (right <= left || bottom <= top) {
            return
        }
        clipRect(left, top, right, bottom) {
            esdeRect(carouselTrans, config.size, config.color, config.colorEnd, config.colorGradientHorizontal)
            for (item in items) {
                val visual = visuals.getOrNull(item.index) ?: continue
                val transform = componentTransform(config, item, visual)
                val selected = item.index == cursor && abs(item.distance) < 1f
                val image = visual.image
                if (image != null) {
                    val useSelected = selected && config.hasImageSelectedColor
                    esdeImage(
                        transform,
                        image.bitmap,
                        image.frame,
                        ImagePaint(
                            color = if (useSelected) config.imageSelectedColor else config.imageColor,
                            colorEnd = if (useSelected) config.imageSelectedColorEnd else config.imageColorEnd,
                            gradientHorizontal = if (useSelected) config.imageSelectedGradientHorizontal else config.imageGradientHorizontal,
                            opacity = item.opacity,
                            saturation = if (config.hasUnfocusedItemSaturation) item.saturation else config.imageSaturation,
                            brightness = config.imageBrightness,
                            dimming = if (config.unfocusedItemDimming != 1f) item.dimming else 1f,
                            cornerRadius = config.imageCornerRadius,
                            linear = config.linearInterpolation,
                        ),
                    )
                    if (config.reflections) {
                        drawReflection(config, item, image, transform)
                    }
                } else {
                    val text = visual.text ?: continue
                    val useSelected = selected && config.hasTextSelectedColor
                    esdeText(
                        transform,
                        text.layout,
                        text.size,
                        config.itemVerticalAlignment,
                        if (useSelected) config.textSelectedColor else config.textColor,
                        if (useSelected) config.textSelectedBackgroundColor else config.textBackgroundColor,
                        Vec2.Zero,
                        config.textBackgroundCornerRadius,
                        item.opacity,
                        if (config.unfocusedItemDimming != 1f) item.dimming else 1f,
                        config.textRelativeScale,
                    )
                }
            }
        }
    }

    private fun DrawScope.drawReflection(config: CarouselConfig, item: CarouselItem, image: CarouselImage, transform: Affine) {
        val height = image.frame.size.y
        val reflection = transform.translate(0f, height).translate(0f, height).scale(1f, -1f)
        esdeImage(
            reflection,
            image.bitmap,
            image.frame,
            ImagePaint(
                color = config.imageColor,
                colorEnd = config.imageColorEnd,
                gradientHorizontal = config.imageGradientHorizontal,
                opacity = item.opacity * config.reflectionsOpacity * (1f - config.reflectionsFalloff.coerceIn(0f, 1f) * 0.5f),
                saturation = if (config.hasUnfocusedItemSaturation) item.saturation else config.imageSaturation,
                dimming = if (config.unfocusedItemDimming != 1f) item.dimming else 1f,
                cornerRadius = config.imageCornerRadius,
                linear = config.linearInterpolation,
            ),
        )
    }

    fun hitTest(config: CarouselConfig, visuals: List<CarouselVisual>, items: List<CarouselItem>, x: Float, y: Float): Int? {
        for (item in items.asReversed()) {
            val visual = visuals.getOrNull(item.index) ?: continue
            val size = itemSize(config, visual)
            if (componentTransform(config, item, visual).contains(size.x, size.y, x, y)) {
                return item.index
            }
        }
        return null
    }
}
