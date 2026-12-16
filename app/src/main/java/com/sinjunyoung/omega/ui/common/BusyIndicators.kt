package com.sinjunyoung.omega.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
private fun rememberFrameMillis(): LongState {
    val elapsed = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) {
            withFrameNanos { elapsed.longValue = (it - start) / 1_000_000 }
        }
    }
    return elapsed
}

@Composable
fun BusyCircle(modifier: Modifier = Modifier.size(40.dp)) {
    val elapsed = rememberFrameMillis()
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        val time = elapsed.longValue
        val stroke = 4.dp.toPx()
        val rotation = (time % CIRCLE_TURN_MS) * 360f / CIRCLE_TURN_MS
        val phase = (time % CIRCLE_SWEEP_MS).toFloat() / CIRCLE_SWEEP_MS
        val sweep = 30f + 240f * (0.5f - 0.5f * cos(2 * PI * phase).toFloat())
        val inset = stroke / 2
        drawArc(
            color = color,
            startAngle = rotation - 90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun BusyBar(modifier: Modifier = Modifier.fillMaxWidth()) {
    val elapsed = rememberFrameMillis()
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier.height(4.dp)) {
        val phase = (elapsed.longValue % BAR_CYCLE_MS).toFloat() / BAR_CYCLE_MS
        val segment = size.width * (0.25f + 0.15f * sin(2 * PI * phase).toFloat())
        val start = (size.width + segment) * phase - segment
        drawRect(color = track, size = size)
        drawRect(
            color = color,
            topLeft = Offset(start.coerceAtLeast(0f), 0f),
            size = Size((start + segment).coerceAtMost(size.width) - start.coerceAtLeast(0f), size.height),
        )
    }
}

private const val CIRCLE_TURN_MS = 1_400L
private const val CIRCLE_SWEEP_MS = 2_000L
private const val BAR_CYCLE_MS = 1_600L
