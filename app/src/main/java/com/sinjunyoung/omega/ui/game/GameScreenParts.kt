package com.sinjunyoung.omega.ui.game

import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import com.sinjunyoung.omega.core.WiiController
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingMappings
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.home.BackgroundWork
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.home.PlayStatsStore
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.platform.CoreProfiles
import com.sinjunyoung.omega.game.ScreenPlacementStore
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.game.ScreenRect
import com.sinjunyoung.omega.game.SingleScreenPlacementStore
import com.sinjunyoung.omega.input.ControlProfiles
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.input.GamepadInput
import com.sinjunyoung.omega.input.InputControl
import com.sinjunyoung.omega.game.GameSettings
import com.sinjunyoung.omega.game.ScreenshotSaver
import com.sinjunyoung.omega.game.StateStore
import com.sinjunyoung.omega.input.rememberGamepadConnected
import com.sinjunyoung.omega.library.CustomBoxart
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.shader.LoadedShader
import com.sinjunyoung.omega.core.libretro.LibretroGpu
import com.sinjunyoung.omega.ui.controls.ControlLayouts
import com.sinjunyoung.omega.ui.controls.ControlsScreen
import com.sinjunyoung.omega.ui.controls.PadButtons
import com.sinjunyoung.omega.ui.gpu.GpuDriverScreen
import com.sinjunyoung.omega.video.VideoSetting
import com.sinjunyoung.omega.video.VideoSettingsStore
import com.sinjunyoung.omega.ui.shader.ShaderLive
import com.sinjunyoung.omega.ui.shader.ShaderScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.sinjunyoung.omega.ui.common.BusyCircle

// The game screen's parts: the play time count, the running game's layout, the start and failure screens

/**
 * Adds the time the game screen is in the foreground to the game's play time. Pausing (screen off, sleep, another app on
 * top) stops the count, so sleep isn't counted; each pause writes what was counted, so a crash loses little. A restart
 * from the menu keeps counting.
 */
@Composable
internal fun PlayTimeRecorder(rom: String) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(rom, owner) {
        val stats = PlayStatsStore.get(AppPaths(context).data)
        var since = -1L
        fun flush() {
            if (since >= 0L) {
                val now = SystemClock.elapsedRealtime()
                val played = now - since
                // On the play database's thread (a failure is logged there): plays.db is on shared storage
                stats.later { addTime(rom, played) }
                since = now
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> since = SystemClock.elapsedRealtime()
                Lifecycle.Event.ON_PAUSE -> {
                    flush()
                    since = -1L
                }
                else -> Unit
            }
        }
        // Adding the observer delivers ON_RESUME at once when the screen is already resumed.
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            flush()
        }
    }
}

@Composable
internal fun RunningLayout(
    holder: GameHolder,
    pad: PadButtons,
    aspectRatio: Float,
    showTouch: Boolean,
    custom: Boolean,
    fit: ScreenFit,
    singleRect: ScreenRect?,
) {
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    if (fit == ScreenFit.Stretch || (fit == ScreenFit.Custom && singleRect != null)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val area = if (fit == ScreenFit.Custom && singleRect != null) singleRect else ScreenRect(0f, 0f, 1f, 1f)
            GameSurface(
                holder = holder,
                modifier = Modifier
                    .offset(x = maxWidth * area.left, y = maxHeight * area.top)
                    .size(width = maxWidth * area.width, height = maxHeight * area.height),
            )
            if (showTouch) {
                OverlayTouchControls(holder, pad, landscape)
            }
        }
        return
    }

    if (custom) {
        Box(modifier = Modifier.fillMaxSize()) {
            GameSurface(holder = holder, modifier = Modifier.fillMaxSize())
            if (showTouch) {
                OverlayTouchControls(holder, pad, landscape)
            }
        }
        return
    }

    if (landscape) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxHeight.value > 0f && aspectRatio > maxWidth.value / maxHeight.value
            GameSurface(
                holder = holder,
                modifier = Modifier
                    .align(Alignment.Center)
                    .then(
                        if (wide) {
                            Modifier.fillMaxWidth().aspectRatio(aspectRatio)
                        } else {
                            Modifier.fillMaxHeight().aspectRatio(aspectRatio, matchHeightConstraintsFirst = true)
                        },
                    ),
            )
            if (showTouch) {
                LandscapeTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
            }
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            GameSurface(
                holder = holder,
                modifier = Modifier.fillMaxWidth().aspectRatio(aspectRatio),
            )
            Spacer(modifier = Modifier.weight(1f))
            if (showTouch) {
                PortraitTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
            }
        }
    }
}

/** The pad over the game, for layouts where the game may lie under it. */
@Composable
private fun BoxScope.OverlayTouchControls(holder: GameHolder, pad: PadButtons, landscape: Boolean) {
    if (landscape) {
        LandscapeTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog)
    } else {
        PortraitTouchControls(pad = pad, onButton = holder::setButton, onAnalog = holder::onAnalog, modifier = Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
    }
}

@Composable
internal fun CenterStatus(message: String, progress: Float?) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (progress != null) {
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(200.dp))
        } else {
            BusyCircle()
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(message, color = Color.White)
    }
}

@Composable
internal fun FailureView(state: GameUiState.Failed, onExit: () -> Unit) {
    val message = when (state.reason) {
        GameFailure.NoCore -> stringResource(R.string.game_error_no_core)
        GameFailure.UnsupportedCore -> stringResource(R.string.game_error_unsupported_core)
        GameFailure.DownloadFailed -> stringResource(R.string.game_error_download)
        GameFailure.LoadFailed -> stringResource(R.string.game_error_load)
        GameFailure.Stopped -> stringResource(R.string.game_error_stopped)
    }
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, color = Color.White)
        state.detail?.let {
            Spacer(modifier = Modifier.height(8.dp))
            Text(it, color = Color.Gray)
        }
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onExit) { Text(stringResource(R.string.common_back)) }
    }
}
