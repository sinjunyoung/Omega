package com.sinjunyoung.omega.ui.esde

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.Vec2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

class TextBox(val layout: TextLayoutResult, val size: Vec2)

object EsdeTextLayout {
    fun measure(
        measurer: TextMeasurer,
        density: Density,
        text: String,
        font: FontFamily,
        fontSize: Float,
        lineSpacing: Float,
        horizontalAlignment: HAlign,
        sizeSpec: Vec2?,
        relativeScale: Float = 1f,
    ): TextBox {
        val lineHeight = fontSize * lineSpacing
        val spec = sizeSpec ?: Vec2.Zero
        val autoWidth = spec.x == 0f
        val autoHeight = !autoWidth && spec.y == 0f
        val content = if (autoWidth) text.replace('\n', ' ') else text
        val style = with(density) {
            TextStyle(
                fontFamily = font,
                fontSize = fontSize.toSp(),
                lineHeight = lineHeight.toSp(),
                textAlign = when (horizontalAlignment) {
                    HAlign.LEFT -> TextAlign.Left
                    HAlign.CENTER -> TextAlign.Center
                    HAlign.RIGHT -> TextAlign.Right
                },
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                platformStyle = PlatformTextStyle(includeFontPadding = false),
            )
        }
        val width = if (autoWidth) null else max(1, (spec.x * relativeScale).roundToInt())
        val constraints = if (width == null) Constraints() else Constraints(minWidth = width, maxWidth = width)
        val maxLines = when {
            autoWidth -> 1
            autoHeight -> Int.MAX_VALUE
            else -> max(1, floor(spec.y * relativeScale / lineHeight).toInt())
        }
        val layout = measurer.measure(
            text = content,
            style = style,
            overflow = TextOverflow.Ellipsis,
            softWrap = !autoWidth,
            maxLines = maxLines,
            constraints = constraints,
        )
        val sizeX = if (autoWidth) layout.size.width.toFloat() else spec.x
        val sizeY = when {
            autoHeight -> layout.size.height.toFloat()
            spec.y == 0f -> lineHeight
            else -> spec.y
        }
        return TextBox(layout, Vec2(sizeX, sizeY))
    }
}
