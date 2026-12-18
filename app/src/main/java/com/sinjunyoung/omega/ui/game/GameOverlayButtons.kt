package com.sinjunyoung.omega.ui.game

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.R
import kotlinx.coroutines.delay
import java.util.Locale

private const val VISIBLE_MILLIS = 5000L

@Composable
fun GameOverlayButtons(
    fastForward: Boolean,
    touches: Int,
    onMenu: () -> Unit,
    onFastForward: () -> Unit,
) {
    val menuLabel = stringResource(R.string.game_menu_open)
    val fastForwardLabel = stringResource(R.string.game_menu_fast_forward)
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(touches) {
        visible = true
        delay(VISIBLE_MILLIS)
        visible = false
    }
    // Top centre: the touch pad's shoulders and the system's corner buttons sit at the sides, so nothing is under it.
    Box(modifier = Modifier.fillMaxSize().overlayInsets(belowShoulders = false)) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OverlayButton("»", fastForward, fastForwardLabel, onFastForward)
                OverlayButton("≡", false, menuLabel, onMenu)
            }
        }
    }
}

@Composable
private fun OverlayButton(glyph: String, active: Boolean, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) colors.primary.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.55f))
            .border(1.5.dp, if (active) colors.onPrimary.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.85f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
    ) {
        Text(glyph, fontSize = 20.sp, color = if (active) colors.onPrimary else Color.White, style = TextStyle(shadow = OverlayShadow))
    }
}

@Composable
fun FpsCounter(belowShoulders: Boolean, frames: () -> Long) {
    var fps by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var lastFrames = frames()
        var lastTime = System.nanoTime()
        while (true) {
            delay(FPS_INTERVAL_MILLIS)
            val nowFrames = frames()
            val nowTime = System.nanoTime()
            val elapsed = nowTime - lastTime
            if (elapsed > 0) {
                fps = ((nowFrames - lastFrames).coerceAtLeast(0L) * 1_000_000_000.0 / elapsed).toFloat()
            }
            lastFrames = nowFrames
            lastTime = nowTime
        }
    }
    Box(modifier = Modifier.fillMaxSize().overlayInsets(belowShoulders)) {
        Text(
            text = String.format(Locale.US, "%.1f FPS", fps),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            style = TextStyle(shadow = OverlayShadow),
            modifier = Modifier
                .align(Alignment.TopStart)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

private fun Modifier.overlayInsets(belowShoulders: Boolean): Modifier =
    if (belowShoulders) {
        padding(start = 16.dp, top = 66.dp, end = 16.dp)
    } else {
        safeDrawingPadding().padding(8.dp)
    }

private val OverlayShadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 3f)

private const val FPS_INTERVAL_MILLIS = 500L
