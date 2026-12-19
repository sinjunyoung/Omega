package com.sinjunyoung.omega.ui.esde

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.airbnb.lottie.AsyncUpdates
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieFeatureFlag
import com.airbnb.lottie.RenderMode
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.AnimationClock
import com.sinjunyoung.omega.esde.AnimationKind
import com.sinjunyoung.omega.esde.AnimationSpec
import com.sinjunyoung.omega.esde.GifFile
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.ThemeElement
import com.sinjunyoung.omega.esde.Vec2
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.max

/**
 * An `<animation>`: a GIF (GIFAnimComponent) or a Lottie animation (LottieAnimComponent, rlottie in ES-DE, lottie-android
 * here). Frames are made on worker threads; the drawing shows [bitmap], the last frame presented.
 */
class AnimationNode private constructor(
    val spec: AnimationSpec,
    private val frames: AnimationFrames,
    val size: Vec2,
) : EsdeNode() {
    override val zIndex: Float get() = spec.zIndex
    override val stationary: Stationary = stationaryOf(spec.stationary)
    override val renderDuringTransitions: Boolean get() = true

    val frame = ImageFrame(size)

    var bitmap: ImageBitmap? by mutableStateOf(null)
        private set

    private val clock = AnimationClock(frames.totalFrames, frames.frameTime, spec.speed, spec.startReverse, spec.alternate, spec.iterationCount)

    /** The first frame shown, made now (setAnimation fills the texture with it). Off the main thread. */
    fun decode() {
        if (bitmap == null) {
            bitmap = frames.now(clock.frameNum.coerceIn(0, frames.totalFrames - 1))
        }
    }

    /** resetComponent(): from the start, playing. */
    fun reset() {
        clock.reset()
    }

    /** One update() and render(): [deltaTime] ms since the last tick. */
    fun tick(deltaTime: Int) {
        clock.update(deltaTime)
        clock.render { index ->
            val image = frames.request(index)
            if (image != null) {
                bitmap = image
            }
            image != null
        }
    }

    /** Frees the frames kept for replaying; the frame on screen stays. */
    fun release() {
        frames.release()
    }

    fun transform(parent: Affine): Affine =
        EsdeTransforms.component(parent, spec.pos, size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)

    fun paint(opacity: Float, dimming: Float) = ImagePaint(
        color = spec.color,
        colorEnd = spec.colorEnd,
        gradientHorizontal = spec.gradientHorizontal,
        opacity = spec.opacity * opacity,
        saturation = spec.saturation,
        brightness = spec.brightness,
        dimming = dimming,
        cornerRadius = spec.cornerRadius,
        linear = spec.linear,
    )

    companion object {
        private const val TAG = "OmegaTheme"

        /** Null when the element isn't drawn (see [AnimationSpec.from]) or the file can't be read. Reads the file; off the main thread. */
        fun create(element: ThemeElement, screen: EsdeScreen, decode: Boolean): AnimationNode? {
            val spec = AnimationSpec.from(element, screen.width, screen.height) ?: return null
            val frames: AnimationFrames = try {
                when (spec.kind) {
                    AnimationKind.GIF -> GifFile.parse(File(spec.path))?.let { GifFrames(it) }
                    AnimationKind.LOTTIE -> LottieFrames.open(spec.path)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Animation ${spec.path} not read: ${e.message}")
                null
            } ?: run {
                Log.w(TAG, "Couldn't load animation file \"${spec.path}\"")
                return null
            }
            val size = spec.size(frames.width, frames.height)
            if (size.x < 1f || size.y < 1f || frames.totalFrames <= 0) {
                return null
            }
            if (frames is LottieFrames) {
                frames.renderSize(max(1, (size.x * spec.scaleFactor).toInt()), max(1, (size.y * spec.scaleFactor).toInt()))
            }
            return AnimationNode(spec, frames, size).also { if (decode) it.decode() }
        }
    }
}

/** Plays [nodes] while composed, from their start (ES-DE resets the shown view's animations when it shows them). */
@Composable
fun AnimationTicker(nodes: List<AnimationNode>) {
    if (nodes.isEmpty()) {
        return
    }
    LaunchedEffect(nodes) {
        nodes.forEach { it.reset() }
        var last = -1L
        while (true) {
            withFrameNanos { now ->
                val delta = if (last < 0) 0 else ((now - last) / 1_000_000L).toInt()
                last = now
                nodes.forEach { it.tick(delta) }
            }
        }
    }
}

/** Frees the animations' kept frames when the view goes. */
@Composable
fun AnimationRelease(key: Any, nodes: () -> List<AnimationNode>) {
    DisposableEffect(key) {
        onDispose { nodes().forEach { it.release() } }
    }
}

/** The frames of one animation file. */
internal abstract class AnimationFrames {
    abstract val width: Int
    abstract val height: Int
    abstract val totalFrames: Int

    /** Milliseconds per frame at speed 1. */
    abstract val frameTime: Double

    /** Bytes of one frame as made. */
    protected abstract val frameBytes: Long

    /** Makes frame [index]; on the calling thread. */
    protected abstract fun make(index: Int): Bitmap?

    private val cache by lazy { AtomicReferenceArray<ImageBitmap?>(totalFrames) }
    private var cached = 0L
    private val busy = AtomicBoolean(false)

    @Volatile
    private var ready: Pair<Int, ImageBitmap>? = null

    /** Frame [index] now, on the calling thread. */
    fun now(index: Int): ImageBitmap? = cache.get(index) ?: make(index)?.asImageBitmap()?.also { keep(index, it) }

    /**
     * Frame [index] if it's made; else null, and it's made on a worker thread (one at a time per file, as ES-DE renders a
     * Lottie frame asynchronously and moves on only when it's done) to be returned by a later call.
     */
    fun request(index: Int): ImageBitmap? {
        cache.get(index)?.let { return it }
        ready?.let { (readyIndex, image) -> if (readyIndex == index) return image }
        if (busy.compareAndSet(false, true)) {
            val from = generation
            workers.execute {
                try {
                    val image = make(index)?.asImageBitmap()
                    if (image != null) {
                        keep(index, image, from)
                        ready = index to image
                    }
                } catch (e: Throwable) {
                    Log.w("OmegaTheme", "Animation frame $index failed: ${e.message}")
                } finally {
                    busy.set(false)
                }
            }
        }
        return null
    }

    /**
     * Keeps a made frame for the next pass while the file stays under [FILE_CACHE] and all animations under [TOTAL_CACHE]
     * (LottieAnimComponent's frame cache, LottieMaxFileCache 150 MiB; the total is lower than ES-DE's 1 GiB for phones).
     * GIFAnimComponent decodes every frame again instead; kept here too, as decoding a GIF frame in Kotlin costs more.
     */
    /**
     * Bumped by [release]: a frame a worker started before it isn't kept after it, or its bytes would stay counted in
     * [totalCached] for good (the view can come back and keep frames again).
     */
    @Volatile
    private var generation = 0

    @Synchronized
    private fun keep(index: Int, image: ImageBitmap, from: Int = generation) {
        if (from != generation || cache.get(index) != null || cached + frameBytes > FILE_CACHE) {
            return
        }
        if (totalCached.addAndGet(frameBytes) > TOTAL_CACHE) {
            totalCached.addAndGet(-frameBytes)
            return
        }
        cache.set(index, image)
        cached += frameBytes
    }

    @Synchronized
    open fun release() {
        generation++
        for (i in 0 until totalFrames) {
            cache.set(i, null)
        }
        totalCached.addAndGet(-cached)
        cached = 0
        ready = null
    }

    companion object {
        const val FILE_CACHE = 150L * 1024 * 1024
        const val TOTAL_CACHE = 512L * 1024 * 1024
        private val totalCached = AtomicLong()
        private val workers = Executors.newFixedThreadPool(2) { runnable -> Thread(runnable, "OmegaAnimation").apply { isDaemon = true } }
    }
}

internal class GifFrames(private val gif: GifFile) : AnimationFrames() {
    override val width: Int get() = gif.width
    override val height: Int get() = gif.height
    override val totalFrames: Int get() = gif.frameCount
    override val frameTime: Double = AnimationClock.gifFrameTime(gif.firstFrameTime)
    override val frameBytes: Long get() = gif.width.toLong() * gif.height * 4

    private val compositor = gif.compositor()

    override fun make(index: Int): Bitmap? = synchronized(compositor) {
        Bitmap.createBitmap(compositor.frame(index), gif.width, gif.height, Bitmap.Config.ARGB_8888)
    }
}

internal class LottieFrames private constructor(private val composition: LottieComposition) : AnimationFrames() {
    // rlottie's size(), totalFrame() and frameRate(): the viewport, op - ip, fr.
    override val width: Int get() = composition.bounds.width()
    override val height: Int get() = composition.bounds.height()
    override val totalFrames: Int = (composition.endFrame - composition.startFrame).toInt()
    override val frameTime: Double = 1000.0 / composition.frameRate.toDouble().coerceAtLeast(1.0)
    override val frameBytes: Long get() = renderWidth.toLong() * renderHeight * 4

    private var renderWidth = 1
    private var renderHeight = 1

    private val drawable = LottieDrawable().apply {
        setAsyncUpdates(AsyncUpdates.DISABLED)
        // Drawn straight into the frame's bitmap, not through a bitmap of its own.
        setRenderMode(RenderMode.HARDWARE)
        enableFeatureFlag(LottieFeatureFlag.MergePathsApi19, true)
        setComposition(composition)
    }

    /** The surface size: the element's size times scaleFactor. */
    fun renderSize(width: Int, height: Int) {
        renderWidth = width
        renderHeight = height
    }

    override fun make(index: Int): Bitmap? = synchronized(drawable) {
        val bitmap = Bitmap.createBitmap(renderWidth, renderHeight, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, renderWidth, renderHeight)
        drawable.setFrame((composition.startFrame + index).toInt())
        drawable.draw(Canvas(bitmap))
        bitmap
    }

    companion object {
        fun open(path: String): LottieFrames? {
            val result = File(path).inputStream().use { LottieCompositionFactory.fromJsonInputStreamSync(it, null) }
            result.exception?.let { Log.w("OmegaTheme", "Couldn't parse Lottie animation file \"$path\": ${it.message}") }
            val composition = result.value ?: return null
            if (composition.bounds.width() <= 0 || composition.bounds.height() <= 0) {
                return null
            }
            return LottieFrames(composition)
        }
    }
}
