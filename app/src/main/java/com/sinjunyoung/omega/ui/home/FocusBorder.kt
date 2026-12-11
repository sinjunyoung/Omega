package com.sinjunyoung.omega.ui.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val FocusFill = Color(0xFFFFFFFF)
private val FocusStroke = Color(0xFFD9D9DE)

@Composable
fun Modifier.focusBorder(visible: Boolean, corner: Dp = 12.dp, width: Dp = 2.dp): Modifier {
    val amount by animateFloatAsState(if (visible) 1f else 0f, tween(140), label = "focus")
    if (amount == 0f) {
        return this
    }
    return drawWithContent {
        val radius = CornerRadius(corner.toPx(), corner.toPx())
        drawRoundRect(color = FocusFill, cornerRadius = radius, alpha = 0.16f * amount)
        drawContent()
        val stroke = width.toPx()
        drawRoundRect(
            color = FocusStroke,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = radius,
            style = Stroke(stroke),
            alpha = 0.9f * amount,
        )
    }
}
