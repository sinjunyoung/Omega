package com.sinjunyoung.omega.ui.esde

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.VAlign
import com.sinjunyoung.omega.esde.Vec2
import kotlin.math.max
import kotlin.math.roundToInt

data class ImagePaint(
    val color: Long = 0xFFFFFFFF,
    val colorEnd: Long = 0xFFFFFFFF,
    val gradientHorizontal: Boolean = true,
    val opacity: Float = 1f,
    val saturation: Float = 1f,
    val brightness: Float = 0f,
    val dimming: Float = 1f,
    val cornerRadius: Float = 0f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    val linear: Boolean = true,
)

fun esdeColor(value: Long): Color = Color(
    red = ((value shr 24) and 0xFF).toInt() / 255f,
    green = ((value shr 16) and 0xFF).toInt() / 255f,
    blue = ((value shr 8) and 0xFF).toInt() / 255f,
    alpha = (value and 0xFF).toInt() / 255f,
)

inline fun DrawScope.withAffine(affine: Affine, block: DrawScope.() -> Unit) {
    val matrix = android.graphics.Matrix()
    matrix.setValues(affine.values())
    val canvas = drawContext.canvas
    canvas.save()
    canvas.nativeCanvas.concat(matrix)
    block()
    canvas.restore()
}

fun DrawScope.esdeRect(affine: Affine, size: Vec2, color: Long, colorEnd: Long = color, horizontal: Boolean = true, cornerRadius: Float = 0f, alpha: Float = 1f) {
    if ((color and 0xFF) == 0L && (colorEnd and 0xFF) == 0L) {
        return
    }
    withAffine(affine) {
        val brush = if (color == colorEnd) {
            null
        } else if (horizontal) {
            Brush.horizontalGradient(listOf(esdeColor(color), esdeColor(colorEnd)), 0f, size.x)
        } else {
            Brush.verticalGradient(listOf(esdeColor(color), esdeColor(colorEnd)), 0f, size.y)
        }
        val radius = CornerRadius(cornerRadius, cornerRadius)
        if (brush != null) {
            drawRoundRect(brush, Offset.Zero, Size(size.x, size.y), radius, alpha = alpha)
        } else {
            drawRoundRect(esdeColor(color), Offset.Zero, Size(size.x, size.y), radius, alpha = alpha)
        }
    }
}

fun DrawScope.esdeImage(
    affine: Affine,
    bitmap: ImageBitmap,
    frame: ImageFrame,
    paint: ImagePaint,
    tile: Boolean = false,
) {
    if (paint.opacity <= 0f) {
        return
    }
    val width = frame.size.x
    val height = frame.size.y
    withAffine(affine) {
        val body: DrawScope.() -> Unit = {
            val solid = paint.color == paint.colorEnd
            val filter = colorFilter(paint, if (solid) paint.color else 0xFFFFFFFF)
            val draw: DrawScope.() -> Unit = {
                if (tile) {
                    val brush = ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
                    drawRect(brush, Offset.Zero, Size(width, height), alpha = if (solid) 1f else 1f, colorFilter = filter)
                } else {
                    val srcLeft = (frame.cropLeft * bitmap.width).roundToInt().coerceIn(0, bitmap.width - 1)
                    val srcTop = (frame.cropTop * bitmap.height).roundToInt().coerceIn(0, bitmap.height - 1)
                    val srcRight = ((1f - frame.cropRight) * bitmap.width).roundToInt().coerceIn(srcLeft + 1, bitmap.width)
                    val srcBottom = ((1f - frame.cropBottom) * bitmap.height).roundToInt().coerceIn(srcTop + 1, bitmap.height)
                    drawImage(
                        image = bitmap,
                        srcOffset = IntOffset(srcLeft, srcTop),
                        srcSize = IntSize(srcRight - srcLeft, srcBottom - srcTop),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(max(1, width.roundToInt()), max(1, height.roundToInt())),
                        colorFilter = filter,
                        filterQuality = if (paint.linear) FilterQuality.Low else FilterQuality.None,
                    )
                }
            }
            if (solid) {
                draw()
            } else {
                val canvas = drawContext.canvas
                canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, width, height), Paint())
                draw()
                val gradient = if (paint.gradientHorizontal) {
                    Brush.horizontalGradient(listOf(esdeColor(paint.color), esdeColor(paint.colorEnd)), 0f, width)
                } else {
                    Brush.verticalGradient(listOf(esdeColor(paint.color), esdeColor(paint.colorEnd)), 0f, height)
                }
                drawRect(gradient, Offset.Zero, Size(width, height), blendMode = BlendMode.Modulate)
                canvas.restore()
            }
        }
        val layered: DrawScope.() -> Unit = {
            if (paint.opacity < 1f) {
                val canvas = drawContext.canvas
                canvas.saveLayer(androidx.compose.ui.geometry.Rect(0f, 0f, width, height), Paint().apply { alpha = paint.opacity })
                body()
                canvas.restore()
            } else {
                body()
            }
        }
        val flipped: DrawScope.() -> Unit = {
            if (paint.flipX || paint.flipY) {
                scale(if (paint.flipX) -1f else 1f, if (paint.flipY) -1f else 1f, Offset(width / 2f, height / 2f)) { layered() }
            } else {
                layered()
            }
        }
        if (paint.cornerRadius > 0f) {
            val path = Path().apply { addRoundRect(RoundRect(0f, 0f, width, height, CornerRadius(paint.cornerRadius, paint.cornerRadius))) }
            clipPath(path) { flipped() }
        } else {
            flipped()
        }
    }
}

private fun colorFilter(paint: ImagePaint, tint: Long): ColorFilter? {
    if (paint.saturation == 1f && paint.brightness == 0f && paint.dimming == 1f && tint == 0xFFFFFFFF) {
        return null
    }
    val tintColor = esdeColor(tint)
    if (paint.saturation == 1f && paint.brightness == 0f && paint.dimming == 1f) {
        return ColorFilter.tint(tintColor, BlendMode.Modulate)
    }
    val matrix = ColorMatrix()
    matrix.setToSaturation(paint.saturation)
    val values = matrix.values
    val factors = floatArrayOf(tintColor.red * paint.dimming, tintColor.green * paint.dimming, tintColor.blue * paint.dimming, tintColor.alpha)
    for (row in 0 until 4) {
        if (row < 3) {
            values[row * 5 + 4] += paint.brightness * 255f
        }
        for (column in 0 until 5) {
            values[row * 5 + column] *= factors[row]
        }
    }
    return ColorFilter.colorMatrix(ColorMatrix(values))
}

fun DrawScope.esdeText(
    affine: Affine,
    layout: TextLayoutResult,
    size: Vec2,
    verticalAlignment: VAlign,
    color: Long,
    backgroundColor: Long?,
    backgroundMargins: Vec2,
    backgroundCornerRadius: Float,
    opacity: Float,
    dimming: Float = 1f,
    relativeScale: Float = 1f,
) {
    if (opacity <= 0f) {
        return
    }
    withAffine(affine) {
        if (backgroundColor != null && (backgroundColor and 0xFF) != 0L) {
            drawRoundRect(
                color = dim(esdeColor(backgroundColor), dimming),
                topLeft = Offset(-backgroundMargins.x, 0f),
                size = Size(size.x + backgroundMargins.x + backgroundMargins.y, size.y),
                cornerRadius = CornerRadius(backgroundCornerRadius, backgroundCornerRadius),
                alpha = opacity,
            )
        }
        val textHeight = layout.size.height.toFloat()
        val textWidth = layout.size.width.toFloat()
        val offsetX = if (relativeScale != 1f) (size.x - textWidth) / 2f else 0f
        val offsetY = when (verticalAlignment) {
            VAlign.TOP -> 0f
            VAlign.BOTTOM -> size.y - textHeight
            VAlign.CENTER -> (size.y - textHeight) / 2f
        }
        drawText(layout, color = dim(esdeColor(color), dimming), topLeft = Offset(offsetX, offsetY), alpha = opacity * esdeColor(color).alpha)
    }
}

private fun dim(color: Color, dimming: Float): Color =
    if (dimming == 1f) color else Color(color.red * dimming, color.green * dimming, color.blue * dimming, color.alpha)
