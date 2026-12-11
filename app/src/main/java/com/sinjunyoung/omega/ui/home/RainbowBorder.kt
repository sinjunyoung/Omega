package com.sinjunyoung.omega.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val rainbow = listOf(
    Color(0xFFFF3B5C),
    Color(0xFFFF9F1C),
    Color(0xFFFFE14D),
    Color(0xFF3DDC84),
    Color(0xFF2EC4FF),
    Color(0xFF5B6CFF),
    Color(0xFFC04DFF),
    Color(0xFFFF3B5C),
)

@Composable
fun Modifier.rainbowBorder(visible: Boolean, corner: Dp = 12.dp, width: Dp = 3.dp): Modifier {
    if (!visible) {
        return this
    }
    val transition = rememberInfiniteTransition(label = "rainbow")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "rainbowAngle",
    )
    return drawWithContent {
        drawContent()
        val stroke = width.toPx()
        val center = Offset(size.width / 2f, size.height / 2f)
        val shader = SweepGradientShader(center, rainbow)
        shader.setLocalMatrix(android.graphics.Matrix().apply { setRotate(angle, center.x, center.y) })
        val brush = ShaderBrush(shader)
        val radius = corner.toPx()
        drawRoundRect(
            brush = brush,
            topLeft = Offset(stroke, stroke),
            size = Size(size.width - stroke * 2f, size.height - stroke * 2f),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(stroke * 2.4f),
            alpha = 0.35f,
        )
        drawRoundRect(
            brush = brush,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(stroke),
        )
    }
}
