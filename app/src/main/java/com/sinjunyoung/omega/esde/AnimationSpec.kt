package com.sinjunyoung.omega.esde

import java.io.File

enum class AnimationKind { GIF, LOTTIE }

/** An `<animation>` element as GIFAnimComponent / LottieAnimComponent apply it (applyTheme). Sizes in pixels. */
class AnimationSpec(
    val kind: AnimationKind,
    val path: String,
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    /** setSize(): the size, or the box for [targetIsMax]; an axis at 0 follows the file's aspect ratio. */
    val target: Vec2,
    val targetIsMax: Boolean,
    /** Lottie only: rendered at this fraction of the size, then scaled up. */
    val scaleFactor: Float,
    val stationary: String?,
    val metadataElement: Boolean,
    val speed: Float,
    val startReverse: Boolean,
    val alternate: Boolean,
    val iterationCount: Int,
    val linear: Boolean,
    val cornerRadius: Float,
    val color: Long,
    val colorEnd: Long,
    val gradientHorizontal: Boolean,
    val brightness: Float,
    val opacity: Float,
    val saturation: Float,
    val zIndex: Float,
) {
    /**
     * setAnimation()'s size for a file of [fileWidth] x [fileHeight] (the GIF's logical screen, the Lottie's viewport): whole
     * pixels, as ES-DE casts them.
     */
    fun size(fileWidth: Int, fileHeight: Int): Vec2 {
        var sizeX = target.x
        var sizeY = target.y
        val width: Long
        val height: Long
        if (targetIsMax || sizeX == 0f || sizeY == 0f) {
            val fw = fileWidth.coerceAtLeast(1)
            val fh = fileHeight.coerceAtLeast(1)
            val ratio = fw.toDouble() / fh.toDouble()
            if (targetIsMax) {
                sizeX = fw.toFloat()
                sizeY = fh.toFloat()
                val scaleX = target.x / sizeX
                val scaleY = target.y / sizeY
                if (scaleX < scaleY) {
                    sizeX *= scaleX
                    sizeY = minOf(sizeY * scaleX, target.y)
                } else {
                    sizeY *= scaleY
                    sizeX = minOf((sizeY / fh) * fw, target.x)
                }
                width = sizeX.toLong()
                height = sizeY.toLong()
            } else if (sizeX == 0f) {
                width = (sizeY.toDouble() * ratio).toLong()
                height = sizeY.toLong()
            } else {
                width = sizeX.toLong()
                height = (sizeX.toDouble() / ratio).toLong()
            }
        } else {
            width = sizeX.toLong()
            height = sizeY.toLong()
        }
        return Vec2(width.coerceAtLeast(0).toFloat(), height.coerceAtLeast(0).toFloat())
    }

    companion object {
        /**
         * Null for what SystemView::populate / GamelistView::populate skip: no path, `visible` false, or an extension other
         * than .gif or .json. A missing file is skipped too (setAnimation logs it and draws nothing).
         */
        fun from(element: ThemeElement, screenWidth: Float, screenHeight: Float): AnimationSpec? {
            if (element.bool("visible") == false) {
                return null
            }
            val path = element.path("path") ?: return null
            val kind = when (File(path).name.substringAfterLast('.', "").let { ".$it" }) {
                ".json" -> AnimationKind.LOTTIE
                ".gif" -> AnimationKind.GIF
                else -> return null
            }
            if (!File(path).isFile) {
                return null
            }
            // Component defaults: 20 % of the screen, at 30 % of it.
            var target = Vec2(screenWidth * 0.2f, screenHeight * 0.2f)
            var targetIsMax = false
            val size = element.pair("size")
            if (size != null) {
                var value = if (size == Vec2.Zero) Vec2(0.01f, 0.01f) else size
                value = Vec2(
                    if (value.x > 0f) value.x.coerceIn(0.01f, 1f) else value.x,
                    if (value.y > 0f) value.y.coerceIn(0.01f, 1f) else value.y,
                )
                target = Vec2(value.x * screenWidth, value.y * screenHeight)
            } else {
                element.pair("maxSize")?.let { maxSize ->
                    val value = maxSize.clamp(0.01f, 1f)
                    target = Vec2(value.x * screenWidth, value.y * screenHeight)
                    targetIsMax = true
                }
            }
            val (startReverse, alternate) = when (element.string("direction")) {
                "reverse" -> true to false
                "alternate" -> false to true
                "alternateReverse" -> true to true
                else -> false to false
            }
            val rotation = element.float("rotation") ?: 0f
            val absRotation = kotlin.math.abs(rotation)
            val linear = when (element.string("interpolation")) {
                "linear" -> true
                "nearest" -> false
                // Linear by default when arbitrarily rotated.
                else -> absRotation != 0f && (kotlin.math.round(absRotation) != absRotation || absRotation.toInt() % 90 != 0)
            }
            val color = element.color("color") ?: 0xFFFFFFFF
            return AnimationSpec(
                kind = kind,
                path = path,
                pos = element.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(screenWidth * 0.3f, screenHeight * 0.3f),
                origin = element.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
                rotation = rotation,
                rotationOrigin = element.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
                target = target,
                targetIsMax = targetIsMax,
                scaleFactor = element.float("scaleFactor")?.coerceIn(0.1f, 1f) ?: 1f,
                stationary = element.string("stationary"),
                metadataElement = element.bool("metadataElement") == true,
                speed = element.float("speed")?.coerceIn(0.2f, 3f) ?: 1f,
                startReverse = startReverse,
                alternate = alternate,
                iterationCount = element.uint("iterationCount")?.coerceIn(0L, 10L)?.toInt() ?: 0,
                linear = linear,
                cornerRadius = (element.float("cornerRadius") ?: 0f).coerceIn(0f, 0.5f) * screenWidth,
                color = color,
                colorEnd = element.color("colorEnd") ?: color,
                gradientHorizontal = element.string("gradientType") != "vertical",
                brightness = element.float("brightness")?.coerceIn(-2f, 2f) ?: 0f,
                opacity = element.float("opacity")?.coerceIn(0f, 1f) ?: 1f,
                saturation = element.float("saturation")?.coerceIn(0f, 1f) ?: 1f,
                zIndex = element.float("zIndex") ?: 35f,
            )
        }
    }
}
