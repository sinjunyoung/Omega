package com.sinjunyoung.omega.esde

import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/** VideoComponent::applyTheme's settings for one `<video>` element, with the screen sizes already applied. */
data class VideoSpec(
    val zIndex: Float,
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val stationary: String?,
    /** RESIZE, MAX or CROP; NATURAL when the theme sets no size (the video's own size). */
    val sizeMode: SizeMode,
    val targetSize: Vec2,
    val cropPos: Vec2,
    /** Where the video area is, for the black frame; ES-DE only draws one when both are non-zero. */
    val areaPos: Vec2,
    val areaSize: Vec2,
    /** The static video (`path`), when its file exists. */
    val staticPath: String?,
    /** `path` was set but its file is missing; ES-DE then shows nothing for this element in the system view. */
    val staticMissing: Boolean,
    val defaultPath: String?,
    val defaultImage: String?,
    val imageTypes: List<String>,
    val imageTypeNone: Boolean,
    val metadataElement: Boolean,
    val scrollFadeIn: Boolean,
    /** 0 is endless. */
    val iterationCount: Int,
    val imageWhenDone: Boolean,
    val audio: Boolean,
    val cornerRadius: Float,
    val color: Long,
    val colorEnd: Long,
    val gradientHorizontal: Boolean,
    val pillarboxes: Boolean,
    val pillarboxThreshold: Vec2,
    /** Milliseconds before the video starts, with the static image shown meanwhile; 0 without an imageType. */
    val startDelay: Int,
    val blackFrame: Boolean,
    val fadeInTime: Float,
    val brightness: Float,
    val opacity: Float,
    val saturation: Float,
) {
    /** mConfig.showStaticImageDelay with a non-zero delay: the image is shown until the video starts. */
    val showsImageDuringDelay: Boolean get() = startDelay != 0

    companion object {
        private const val DEFAULT_DELAY_MS = 1500

        fun from(element: ThemeElement, screenWidth: Float, screenHeight: Float, defaultZIndex: Float = 30f): VideoSpec {
            val scale = Vec2(screenWidth, screenHeight)
            fun clampArea(value: Vec2): Vec2 = Vec2(
                if (value.x > 0f) value.x.coerceIn(0.01f, 2f) else value.x,
                if (value.y > 0f) value.y.coerceIn(0.01f, 2f) else value.y,
            )
            var sizeMode = SizeMode.NATURAL
            var target = Vec2.Zero
            var cropPos = Vec2(0.5f, 0.5f)
            when {
                element.has("size") -> {
                    var size = element.pair("size")!!
                    if (size.x == 0f && size.y == 0f) {
                        size = Vec2(0.01f, 0.01f)
                    }
                    target = clampArea(size) * scale
                    sizeMode = SizeMode.RESIZE
                }
                element.has("maxSize") -> {
                    target = element.pair("maxSize")!!.clamp(0.01f, 2f) * scale
                    sizeMode = SizeMode.MAX
                }
                element.has("cropSize") -> {
                    target = element.pair("cropSize")!!.clamp(0.01f, 2f) * scale
                    element.pair("cropPos")?.let { cropPos = it.clamp(0f, 1f) }
                    sizeMode = SizeMode.CROP
                }
            }
            val pos = element.pair("pos")?.let { it * scale } ?: Vec2.Zero

            val path = element.path("path")
            val staticPath = path?.takeIf { File(it).isFile }
            val imageTypes = imageTypes(element.string("imageType"))
            var startDelay = DEFAULT_DELAY_MS
            element.float("delay")?.let { startDelay = (it.coerceIn(0f, 15f) * 1000f).toInt() }
            if (imageTypes.isEmpty()) {
                startDelay = 0
            }
            val iterationCount = element.uint("iterationCount")?.coerceIn(0L, 10L)?.toInt() ?: 0
            val color = element.color("color") ?: 0xFFFFFFFF
            val opacity = when {
                element.bool("visible") == false -> 0f
                else -> element.float("opacity")?.coerceIn(0f, 1f) ?: 1f
            }
            val threshold = element.pair("pillarboxThreshold")?.let { Vec2(it.x.coerceIn(0.2f, 1f), it.y.coerceIn(0.2f, 1f)) } ?: Vec2(0.85f, 0.90f)
            return VideoSpec(
                zIndex = element.float("zIndex") ?: defaultZIndex,
                pos = pos,
                origin = element.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
                rotation = element.float("rotation") ?: 0f,
                rotationOrigin = element.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
                stationary = element.string("stationary"),
                sizeMode = sizeMode,
                targetSize = target,
                cropPos = cropPos,
                areaPos = pos,
                areaSize = target,
                staticPath = staticPath,
                staticMissing = path != null && staticPath == null,
                defaultPath = element.path("default")?.takeIf { File(it).isFile },
                defaultImage = element.path("defaultImage"),
                imageTypes = imageTypes,
                imageTypeNone = "none" in imageTypes,
                metadataElement = element.bool("metadataElement") == true,
                scrollFadeIn = element.bool("scrollFadeIn") == true,
                iterationCount = iterationCount,
                imageWhenDone = iterationCount != 0 && element.string("onIterationsDone") == "image",
                audio = element.bool("audio") ?: true,
                cornerRadius = (element.float("videoCornerRadius")?.coerceIn(0f, 0.5f) ?: 0f) * screenWidth,
                color = color,
                colorEnd = element.color("colorEnd") ?: color,
                gradientHorizontal = element.string("gradientType") != "vertical",
                pillarboxes = element.bool("pillarboxes") ?: true,
                pillarboxThreshold = threshold,
                startDelay = startDelay,
                blackFrame = element.string("fadeInType") != "transparent",
                fadeInTime = (element.float("fadeInTime")?.coerceIn(0f, 8f) ?: 1f) * 1000f,
                brightness = element.float("brightness")?.coerceIn(-2f, 2f) ?: 0f,
                opacity = opacity,
                saturation = element.float("saturation")?.coerceIn(0f, 1f) ?: 1f,
            )
        }

        /** VideoComponent's imageType list; a duplicate or unknown type empties it, as there. */
        fun imageTypes(value: String?): List<String> {
            if (value == null) {
                return emptyList()
            }
            val types = value.split(',', ' ', '\t', '\n').filter { it.isNotEmpty() }
            if (types.any { it !in supportedImageTypes } || types.toSet().size != types.size) {
                return emptyList()
            }
            return types
        }

        private val supportedImageTypes = setOf(
            "image", "miximage", "marquee", "screenshot", "titlescreen", "cover", "backcover", "3dbox", "physicalmedia", "fanart", "none",
        )
    }
}

/**
 * Where a playing video goes: VideoFFmpegComponent::resize for its size and the part of the frame shown (u and v run from
 * the top left), and calculateBlackFrame for the black rectangle behind it, relative to the video's top left.
 */
data class VideoLayout(
    val size: Vec2,
    val u0: Float,
    val v0: Float,
    val u1: Float,
    val v1: Float,
    val blackFramePos: Vec2?,
    val blackFrameSize: Vec2?,
    /** Pillarboxes with an origin other than the centre move the video (and its frame) by this much. */
    val videoOffset: Vec2 = Vec2.Zero,
)

object VideoSizing {
    fun layout(spec: VideoSpec, videoWidth: Int, videoHeight: Int): VideoLayout? {
        if (videoWidth <= 0 || videoHeight <= 0) {
            return null
        }
        val texture = Vec2(videoWidth.toFloat(), videoHeight.toFloat())
        val target = spec.targetSize
        var size: Vec2
        var topLeft = Vec2.Zero
        var bottomRight = Vec2(1f, 1f)
        var offset = Vec2.Zero
        when (spec.sizeMode) {
            SizeMode.MAX -> {
                val scaleX = target.x / texture.x
                val scaleY = target.y / texture.y
                val factor = if (scaleX < scaleY) scaleX else scaleY
                val height = texture.y * factor
                size = Vec2((height / texture.y) * texture.x, height)
            }
            SizeMode.CROP -> {
                val factor = max(target.x / texture.x, target.y / texture.y)
                size = texture * factor
                if (round(size.y) > round(target.y)) {
                    val crop = 1f - (target.y / round(size.y))
                    topLeft = Vec2(0f, crop / 2f)
                    bottomRight = Vec2(1f, 1f - crop / 2f)
                    size = Vec2(size.x, size.y - size.y * crop)
                    if (spec.cropPos.y != 0.5f) {
                        offset = Vec2(0f, crop * (spec.cropPos.y + 0.5f) - crop)
                    }
                } else {
                    val crop = 1f - (target.x / round(size.x))
                    topLeft = Vec2(crop / 2f, 0f)
                    bottomRight = Vec2(1f - crop / 2f, 1f)
                    size = Vec2(size.x - size.x * crop, size.y)
                    if (spec.cropPos.x != 0.5f) {
                        offset = Vec2(crop - crop * (spec.cropPos.x + 0.5f), 0f)
                    }
                }
            }
            else -> {
                size = if (target == Vec2.Zero) texture else target
                if (target.x == 0f && target.y != 0f) {
                    size = Vec2((target.y / texture.y) * texture.x, target.y)
                } else if (target.x != 0f && target.y == 0f) {
                    val height = (target.x / texture.x) * texture.y
                    size = Vec2((height / texture.y) * texture.x, height)
                }
            }
        }
        // The vertex texture coordinates of VideoFFmpegComponent::render, turned from GL's bottom-up v to top-down.
        val u0 = topLeft.x - offset.x
        val u1 = bottomRight.x - offset.x
        val v0 = topLeft.y + offset.y
        val v1 = bottomRight.y + offset.y

        var framePos: Vec2? = null
        var frameSize: Vec2? = null
        if (spec.areaPos != Vec2.Zero && spec.areaSize != Vec2.Zero) {
            if (spec.pillarboxes) {
                val area = spec.areaSize
                val threshold = spec.pillarboxThreshold
                val rectWidth: Float
                val rectHeight: Float
                if (size.x > size.y) {
                    rectHeight = if (size.y < area.y && size.y / area.y < threshold.y) area.y else size.y
                    rectWidth = if (size.x < area.x && size.x / area.x < threshold.x) area.x else size.x
                } else {
                    rectWidth = if (size.x <= area.x && size.x / area.x < threshold.x) area.x else size.x
                    rectHeight = size.y
                }
                var offsetX = 0f
                var offsetY = 0f
                if (spec.origin != Vec2(0.5f, 0.5f)) {
                    if (rectWidth > size.x) {
                        offsetX -= (rectWidth - size.x) * (spec.origin.x - 0.5f)
                    } else if (rectHeight > size.y) {
                        offsetY -= (rectHeight - size.y) * (spec.origin.y - 0.5f)
                    }
                }
                // render() moves the video by the same offset, so the frame sits where it was meant to and the video in it.
                framePos = Vec2(-(rectWidth - size.x) / 2f, -(rectHeight - size.y) / 2f)
                frameSize = Vec2(rectWidth, rectHeight)
                return VideoLayout(size, u0, v0, u1, v1, framePos, frameSize).withVideoOffset(Vec2(offsetX, offsetY))
            }
            framePos = Vec2.Zero
            frameSize = size
        }
        return VideoLayout(size, u0, v0, u1, v1, framePos, frameSize)
    }

    /** ES-DE places the black frame at -offset/2 + blackFrameOffset and then moves the video itself by blackFrameOffset. */
    private fun VideoLayout.withVideoOffset(offset: Vec2): VideoLayout {
        if (abs(offset.x) < 1e-6f && abs(offset.y) < 1e-6f) {
            return this
        }
        return copy(blackFramePos = blackFramePos?.let { it + offset }, videoOffset = offset)
    }
}
