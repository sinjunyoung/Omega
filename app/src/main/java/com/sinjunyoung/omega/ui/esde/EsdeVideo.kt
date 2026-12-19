package com.sinjunyoung.omega.ui.esde

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadataRetriever
import android.util.Log
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.VideoLayout
import com.sinjunyoung.omega.esde.VideoSizing
import com.sinjunyoung.omega.esde.VideoSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A `<video>` element of the system view; drawn by its own [EsdeVideoLayer] between the Canvas layers, never by drawNode.
 * Without a static video it shows what a gameselector picked: [binding] says which, [imageElement] is its image part.
 */
class VideoNode(
    val spec: VideoSpec,
    override val stationary: Stationary,
    val binding: com.sinjunyoung.omega.esde.GameSelectorBinding? = null,
    val imageElement: com.sinjunyoung.omega.esde.ThemeElement? = null,
) : EsdeNode() {
    override val zIndex: Float get() = spec.zIndex
    override val renderDuringTransitions: Boolean get() = true
}

/**
 * One playing video, as VideoFFmpegComponent drives it: [start] waits out the delay (the static image shows meanwhile), then
 * plays from the start; every pass fades in again from transparent or the black frame, and after [VideoSpec.iterationCount]
 * passes it stops ([done]). Audio only when the theme allows it.
 */
class EsdeVideoPlayer(
    private val context: Context,
    val path: String,
    val spec: VideoSpec,
    private val scope: CoroutineScope,
) {
    /** mIsPlaying: the video has been started, so the static image is no longer shown. */
    var started by mutableStateOf(false)
        private set

    /** All passes played; ES-DE then shows the static image (onIterationsDone image) or nothing. */
    var done by mutableStateOf(false)
        private set

    var videoSize by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    var fadeIn by mutableFloatStateOf(0f)
        private set

    private var player: ExoPlayer? = null
    private var view: TextureView? = null
    private var startJob: Job? = null
    private var fadeJob: Job? = null
    private var playCount = 0
    private var paused = false
    private var released = false

    fun start(delayMs: Int) {
        if (startJob != null || released) {
            return
        }
        startJob = scope.launch {
            val probed = withContext(Dispatchers.IO) { probeSize(path) }
            if (probed == null) {
                Log.w(TAG, "Video $path couldn't be read")
                return@launch
            }
            videoSize = probed
            if (delayMs > 0) {
                delay(delayMs.toLong())
            }
            // One player at a time makes or frees its decoders: making two at once while others were freed aborted the
            // process inside Android's MediaCodec (decStrong() called too many times, in CreateByComponentName).
            VideoCodecGate.mutex.withLock {
                if (released) {
                    return@withLock
                }
                val ready = CompletableDeferred<Unit>()
                createPlayer(ready)
                started = true
                withTimeoutOrNull(CODEC_SETTLE_MS) { ready.await() }
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun createPlayer(ready: CompletableDeferred<Unit>) {
        val exo = ExoPlayer.Builder(context).build()
        exo.volume = if (spec.audio) 1f else 0f
        // ExoPlayer loops the file itself instead of ending it and seeking back: going through the end of stream and a
        // seek flushes the hardware decoder, and that restart is where garbage frames showed up. The last pass
        // (iterationCount) plays without the repeat so that it ends.
        exo.repeatMode = if (spec.iterationCount == 1) Player.REPEAT_MODE_OFF else Player.REPEAT_MODE_ONE
        exo.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                restartFade()
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) {
                    val width = (size.width * size.pixelWidthHeightRatio).roundToInt()
                    videoSize = width to size.height
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    return
                }
                // handleLooping: each new pass fades in again; the one before the last turns the repeat off.
                playCount++
                if (spec.iterationCount != 0 && playCount >= spec.iterationCount - 1) {
                    exo.repeatMode = Player.REPEAT_MODE_OFF
                }
                restartFade()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    ready.complete(Unit)
                }
                if (playbackState == Player.STATE_ENDED) {
                    done = true
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                ready.complete(Unit)
                // A file that can't be played (a broken download) shows the static image again, as before it started,
                // in place of an empty frame.
                Log.w(TAG, "Video $path failed: ${error.errorCodeName} ${error.message}")
                if (player === exo) {
                    started = false
                    fadeJob?.cancel()
                    player = null
                    view?.let(exo::clearVideoTextureView)
                    VideoCodecGate.release(exo)
                }
            }
        })
        Log.i(TAG, "playing video $path")
        exo.setMediaItem(MediaItem.fromUri(android.net.Uri.fromFile(File(path))))
        exo.prepare()
        view?.let(exo::setVideoTextureView)
        exo.playWhenReady = !paused
        player = exo
    }

    private fun restartFade() {
        fadeJob?.cancel()
        fadeJob = scope.launch {
            val duration = spec.fadeInTime
            if (duration <= 0f) {
                fadeIn = 1f
                return@launch
            }
            val begin = withFrameMillis { it }
            fadeIn = 0f
            while (isActive && fadeIn < 1f) {
                val now = withFrameMillis { it }
                fadeIn = ((now - begin) / duration).coerceIn(0f, 1f)
            }
        }
    }

    fun attach(textureView: TextureView) {
        if (view === textureView) {
            return
        }
        view = textureView
        player?.setVideoTextureView(textureView)
    }

    fun detach(textureView: TextureView) {
        if (view === textureView) {
            player?.clearVideoTextureView(textureView)
            view = null
        }
    }

    fun pause() {
        paused = true
        player?.playWhenReady = false
    }

    fun resume() {
        paused = false
        player?.playWhenReady = true
    }

    fun release() {
        released = true
        startJob?.cancel()
        fadeJob?.cancel()
        player?.let { exo ->
            // Silent and still at once; its decoders are freed when no other player is making its own.
            exo.playWhenReady = false
            exo.volume = 0f
            view?.let(exo::clearVideoTextureView)
            VideoCodecGate.release(exo)
        }
        player = null
        view = null
    }

    companion object {
        private const val TAG = "OmegaTheme"

        /** How long a new player holds the gate at most while its decoders start. */
        private const val CODEC_SETTLE_MS = 1500L
        private val sizes = HashMap<String, Pair<Int, Int>>()

        /** The display size, with the rotation of phone recordings applied. */
        private fun probeSize(path: String): Pair<Int, Int>? {
            synchronized(sizes) { sizes[path]?.let { return it } }
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(path)
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val size = if (rotation % 180 != 0) height to width else width to height
                synchronized(sizes) { sizes[path] = size }
                size
            } catch (e: Exception) {
                null
            } finally {
                retriever.release()
            }
        }
    }
}

/** Lets one ES-DE video player at a time make or free its MediaCodec decoders. */
private object VideoCodecGate {
    val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun release(player: ExoPlayer) {
        scope.launch { mutex.withLock { player.release() } }
    }
}

/** Where a video goes this frame: the parent transform (a system page's slide), and the view's fade and dimming. */
class VideoPlacement(val parent: Affine, val visible: Boolean, val opacity: Float, val dimming: Float)

/** Plays [player] for as long as it's in the composition, pausing while the app is in the background. */
@Composable
fun VideoLifecycle(player: EsdeVideoPlayer?) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val target = player ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> target.pause()
                Lifecycle.Event.ON_START -> target.resume()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            target.release()
        }
    }
}

/**
 * A playing video between two Canvas layers: VideoFFmpegComponent::render with a TextureView. The black frame (fadeInType
 * black, pillarboxes) is the container's background; the colour shift, saturation, brightness and dimming are a colour
 * matrix on the TextureView's layer; corners are clipped by an outline. [placement] is read in the layer phase only, so
 * slides and fades don't recompose.
 */
@Composable
fun EsdeVideoLayer(player: EsdeVideoPlayer, placement: () -> VideoPlacement?) {
    val spec = player.spec
    val size = player.videoSize
    if (!player.started || player.done || size == null) {
        return
    }
    val layout = remember(size) { VideoSizing.layout(spec, size.first, size.second) } ?: return
    val frameShown = spec.blackFrame && layout.blackFrameSize != null
    val left = minOf(layout.videoOffset.x, if (frameShown) layout.blackFramePos!!.x else layout.videoOffset.x)
    val top = minOf(layout.videoOffset.y, if (frameShown) layout.blackFramePos!!.y else layout.videoOffset.y)
    val right = maxOf(layout.videoOffset.x + layout.size.x, if (frameShown) layout.blackFramePos!!.x + layout.blackFrameSize!!.x else Float.NEGATIVE_INFINITY)
    val bottom = maxOf(layout.videoOffset.y + layout.size.y, if (frameShown) layout.blackFramePos!!.y + layout.blackFrameSize!!.y else Float.NEGATIVE_INFINITY)
    val width = (right - left).roundToInt().coerceAtLeast(1)
    val height = (bottom - top).roundToInt().coerceAtLeast(1)
    val holder = remember { arrayOfNulls<TextureView>(1) }

    // The fade and the dimming change every frame of an animation: set on the views directly instead of recomposing.
    LaunchedEffect(player) {
        snapshotFlow { player.fadeIn }.collect { holder[0]?.alpha = it }
    }
    LaunchedEffect(player, layout) {
        snapshotFlow { placement()?.dimming ?: 1f }.collect { dimming ->
            holder[0]?.setLayerPaint(Paint().apply { colorFilter = videoColorFilter(spec, dimming) })
        }
    }

    AndroidView(
        factory = { context ->
            val texture = TextureView(context).apply {
                isOpaque = false
                alpha = Snapshot.withoutReadObservation { player.fadeIn }
            }
            holder[0] = texture
            FrameLayout(context).apply {
                clipChildren = true
                addView(texture)
            }
        },
        update = { container ->
            val texture = holder[0] ?: return@AndroidView
            if (frameShown) {
                container.background = GradientDrawable().apply {
                    setColor(android.graphics.Color.BLACK)
                    cornerRadius = spec.cornerRadius
                }
            } else {
                container.background = null
            }
            val params = FrameLayout.LayoutParams(layout.size.x.roundToInt().coerceAtLeast(1), layout.size.y.roundToInt().coerceAtLeast(1))
            params.leftMargin = (layout.videoOffset.x - left).roundToInt()
            params.topMargin = (layout.videoOffset.y - top).roundToInt()
            texture.layoutParams = params
            texture.setTransform(cropMatrix(layout))
            // update re-runs on every state it reads; the dimming is followed by the effect above instead.
            val dimming = Snapshot.withoutReadObservation { placement()?.dimming ?: 1f }
            texture.setLayerPaint(Paint().apply { colorFilter = videoColorFilter(spec, dimming) })
            if (spec.cornerRadius > 0f && videoCorners(spec, layout)) {
                texture.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, spec.cornerRadius)
                    }
                }
                texture.clipToOutline = true
            } else {
                texture.clipToOutline = false
            }
            player.attach(texture)
        },
        onRelease = { _ -> holder[0]?.let(player::detach) },
        modifier = Modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                val current = placement()
                if (current == null || !current.visible) {
                    alpha = 0f
                    return@graphicsLayer
                }
                val transform = EsdeTransforms.component(current.parent, spec.pos, layout.size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)
                    .translate(left, top)
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = transform.tx
                translationY = transform.ty
                rotationZ = Math.toDegrees(atan2(transform.b, transform.a).toDouble()).toFloat()
                val scale = hypot(transform.a, transform.b)
                scaleX = scale
                scaleY = scale
                alpha = (spec.opacity * current.opacity).coerceIn(0f, 1f)
            },
    )
}

/** The part of the frame ES-DE shows (cropSize), stretched over the TextureView, which otherwise fills itself with the whole frame. */
private fun cropMatrix(layout: VideoLayout): android.graphics.Matrix {
    val matrix = android.graphics.Matrix()
    val spanU = (layout.u1 - layout.u0).takeIf { it > 0f } ?: 1f
    val spanV = (layout.v1 - layout.v0).takeIf { it > 0f } ?: 1f
    matrix.setScale(1f / spanU, 1f / spanV)
    matrix.postTranslate(-layout.u0 / spanU * layout.size.x, -layout.v0 / spanV * layout.size.y)
    return matrix
}

/** render(): the video's own corners aren't rounded when wide pillarboxes or letterboxes surround it. */
private fun videoCorners(spec: VideoSpec, layout: VideoLayout): Boolean {
    if (!spec.pillarboxes) {
        return true
    }
    val frame = layout.blackFrameSize ?: return true
    val radius = spec.cornerRadius
    return !((frame.x > layout.size.x && frame.x - layout.size.x >= radius * 2f) || (frame.y > layout.size.y && frame.y - layout.size.y >= radius * 2f))
}

/**
 * The image shader's colour shift, saturation, brightness and dimming as one matrix. A gradient (colorEnd) can't be a single
 * matrix, so a video gets the average of its two colours.
 */
fun videoColorFilter(spec: VideoSpec, dimming: Float): ColorMatrixColorFilter? {
    val tint = if (spec.color == spec.colorEnd) spec.color else averageColor(spec.color, spec.colorEnd)
    if (spec.saturation == 1f && spec.brightness == 0f && dimming == 1f && tint == 0xFFFFFFFF) {
        return null
    }
    val color = esdeColor(tint)
    val matrix = ColorMatrix()
    matrix.setSaturation(spec.saturation)
    val values = matrix.array
    val factors = floatArrayOf(color.red * dimming, color.green * dimming, color.blue * dimming, color.alpha)
    for (row in 0 until 4) {
        if (row < 3) {
            values[row * 5 + 4] += spec.brightness * 255f
        }
        for (column in 0 until 5) {
            values[row * 5 + column] *= factors[row]
        }
    }
    return ColorMatrixColorFilter(values)
}

private fun averageColor(first: Long, second: Long): Long {
    var result = 0L
    for (shift in listOf(24, 16, 8, 0)) {
        val channel = (((first shr shift) and 0xFF) + ((second shr shift) and 0xFF)) / 2
        result = result or (channel shl shift)
    }
    return result
}
