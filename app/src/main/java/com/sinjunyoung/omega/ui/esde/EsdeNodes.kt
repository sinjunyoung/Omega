package com.sinjunyoung.omega.ui.esde

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.ImageSizing
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.SizeMode
import com.sinjunyoung.omega.esde.ThemeElement
import com.sinjunyoung.omega.esde.VAlign
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.applyLetterCase
import java.io.File

enum class Stationary { NEVER, ALWAYS, WITHIN_VIEW, BETWEEN_VIEWS }

data class EsdeScreen(val width: Float, val height: Float) {
    val vertical: Boolean get() = height > width

    val fontReference: Float get() = if (vertical) width else height

    val mediumFont: Float get() = (if (vertical) 0.040f else 0.045f) * minOf(width, height)

    fun denormalize(value: Vec2): Vec2 = Vec2(value.x * width, value.y * height)
}

sealed class EsdeNode {
    abstract val zIndex: Float
    abstract val stationary: Stationary
    abstract val renderDuringTransitions: Boolean
}

class ImageNode(
    override val zIndex: Float,
    override val stationary: Stationary,
    override val renderDuringTransitions: Boolean,
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val frame: ImageFrame,
    val rasterSize: Vec2,
    bitmap: ImageBitmap?,
    val tile: Boolean,
    val tileSize: Vec2,
    val color: Long,
    val colorEnd: Long,
    val gradientHorizontal: Boolean,
    val cornerRadius: Float,
    val flipX: Boolean,
    val flipY: Boolean,
    val opacity: Float,
    val saturation: Float,
    val brightness: Float,
    val linearInterpolation: Boolean,
    /** The image file, when [bitmap] is decoded later ([decode]) instead of when the node is made. */
    private val deferredPath: String? = null,
) : EsdeNode() {
    val size: Vec2 get() = frame.size

    /** Drawn once decoded; a node made with `decode = false` gets its pixels from [decode]. */
    var bitmap: ImageBitmap? by mutableStateOf(bitmap)
        private set

    val pending: Boolean get() = bitmap == null && deferredPath != null

    /** Decodes a deferred image; off the main thread. The drawing picks it up when it's set. */
    fun decode(assets: EsdeAssets) {
        val path = deferredPath ?: return
        if (bitmap != null) {
            return
        }
        assets.bitmap(path, rasterSize.x, rasterSize.y)?.let { bitmap = it }
    }

    fun transform(parent: Affine, scale: Float = 1f): Affine =
        EsdeTransforms.component(parent, pos, size, origin, scale, rotation, rotationOrigin)
}

class TextNode(
    override val zIndex: Float,
    override val stationary: Stationary,
    override val renderDuringTransitions: Boolean,
    val pos: Vec2,
    val sizeSpec: Vec2?,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val text: String,
    val systemdata: String?,
    val font: FontFamily,
    val fontSize: Float,
    val lineSpacing: Float,
    val color: Long,
    val backgroundColor: Long?,
    val backgroundMargins: Vec2,
    val backgroundCornerRadius: Float,
    val horizontalAlignment: HAlign,
    val verticalAlignment: VAlign,
    val letterCase: LetterCase,
    val opacity: Float,
    val relativeScale: Float = 1f,
) : EsdeNode() {
    fun displayText(value: String = text): String = applyLetterCase(value, letterCase)

    fun withText(value: String): TextNode = TextNode(
        zIndex, stationary, renderDuringTransitions, pos, sizeSpec, origin, rotation, rotationOrigin, value, systemdata, font, fontSize,
        lineSpacing, color, backgroundColor, backgroundMargins, backgroundCornerRadius, horizontalAlignment, verticalAlignment, letterCase,
        opacity, relativeScale,
    )
}

object EsdeTransforms {
    fun component(parent: Affine, pos: Vec2, size: Vec2, origin: Vec2, scale: Float, rotation: Float, rotationOrigin: Vec2): Affine {
        var transform = parent.translate(Affine.round(pos.x), Affine.round(pos.y))
        if (scale != 1f) {
            transform = transform.scale(scale)
        }
        if (rotation != 0f) {
            val xOff = (origin.x - rotationOrigin.x) * size.x
            val yOff = (origin.y - rotationOrigin.y) * size.y
            transform = transform.translate(-xOff, -yOff).rotate(rotation).translate(xOff, yOff)
        }
        return transform.translate(Affine.round(-origin.x * size.x), Affine.round(-origin.y * size.y))
    }
}

fun stationaryOf(value: String?): Stationary = when (value) {
    "always" -> Stationary.ALWAYS
    "withinView" -> Stationary.WITHIN_VIEW
    "betweenViews" -> Stationary.BETWEEN_VIEWS
    else -> Stationary.NEVER
}

object EsdeNodeFactory {
    /** [decode] false leaves the pixels for [ImageNode.decode]; the size is still read from the file's header. */
    fun image(element: ThemeElement, screen: EsdeScreen, assets: EsdeAssets, defaultZIndex: Float, overridePath: String? = null, decode: Boolean = true): ImageNode? {
        if (element.bool("visible") == false) {
            return null
        }
        val path = overridePath
            ?: element.path("path")?.takeIf { File(it).isFile }
            ?: element.path("default")?.takeIf { File(it).isFile }
        val tile = element.bool("tile") == true && path != null
        var mode = SizeMode.NATURAL
        var target = Vec2.Zero
        var cropPos = Vec2(0.5f, 0.5f)
        element.pair("size")?.let { raw ->
            var size = if (raw == Vec2.Zero) Vec2(0.001f, 0.001f) else raw
            size = Vec2(if (size.x > 0f) size.x.coerceIn(0.001f, 3f) else size.x, if (size.y > 0f) size.y.coerceIn(0.001f, 3f) else size.y)
            mode = SizeMode.RESIZE
            target = screen.denormalize(size)
        } ?: element.pair("maxSize")?.let { raw ->
            mode = SizeMode.MAX
            target = screen.denormalize(raw.clamp(0.001f, 3f))
        } ?: element.pair("cropSize")?.let { raw ->
            mode = SizeMode.CROP
            target = screen.denormalize(raw.clamp(0.001f, 3f))
            element.pair("cropPos")?.let { cropPos = it.clamp(0f, 1f) }
        }

        var tileSize = Vec2.Zero
        if (tile) {
            element.pair("tileSize")?.let { raw ->
                if (raw != Vec2.Zero) {
                    tileSize = screen.denormalize(raw.clamp(0f, 1f))
                }
            }
        }

        val source = path?.let(assets::sourceSize)
        val frame = if (source == null) {
            ImageFrame(Vec2(target.x.coerceAtLeast(0f), target.y.coerceAtLeast(0f)))
        } else {
            ImageSizing.frame(source, target, mode, cropPos, screen.width, screen.height, tile)
        }
        val rasterSize = when {
            source == null -> frame.size
            tile -> tileSizeFor(source, tileSize)
            mode == SizeMode.CROP -> {
                val factor = maxOf(target.x / source.x, target.y / source.y)
                Vec2(source.x * factor, source.y * factor)
            }
            else -> frame.size
        }
        val bitmap = if (decode) path?.let { assets.bitmap(it, rasterSize.x, rasterSize.y) } else null
        val color = element.color("color") ?: 0xFFFFFFFF
        val rotation = element.float("rotation") ?: 0f
        val interpolation = element.string("interpolation")
        val linear = when (interpolation) {
            "linear" -> true
            "nearest" -> false
            else -> rotation != 0f && (rotation % 90f != 0f)
        }
        return ImageNode(
            zIndex = element.float("zIndex") ?: defaultZIndex,
            stationary = stationaryOf(element.string("stationary")),
            renderDuringTransitions = element.bool("renderDuringTransitions") ?: false,
            pos = element.pair("pos")?.let(screen::denormalize) ?: Vec2.Zero,
            origin = element.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
            rotation = rotation,
            rotationOrigin = element.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
            frame = frame,
            rasterSize = rasterSize,
            bitmap = bitmap,
            tile = tile,
            tileSize = rasterSize,
            color = color,
            colorEnd = element.color("colorEnd") ?: color,
            gradientHorizontal = element.string("gradientType") != "vertical",
            cornerRadius = (element.float("cornerRadius") ?: 0f).coerceIn(0f, 0.5f) * screen.width,
            flipX = element.bool("flipHorizontal") == true,
            flipY = element.bool("flipVertical") == true,
            opacity = when {
                element.bool("visible") == false -> 0f
                else -> element.float("opacity")?.coerceIn(0f, 1f) ?: 1f
            },
            saturation = element.float("saturation")?.coerceIn(0f, 1f) ?: 1f,
            brightness = element.float("brightness")?.coerceIn(-2f, 2f) ?: 0f,
            linearInterpolation = linear,
            deferredPath = if (decode) null else path,
        )
    }

    private fun tileSizeFor(source: Vec2, tileSize: Vec2): Vec2 {
        if (tileSize.x == 0f && tileSize.y == 0f) {
            return source
        }
        val ratio = source.x / source.y
        return when {
            tileSize.x == 0f -> Vec2(Affine.round(tileSize.y * ratio), tileSize.y)
            tileSize.y == 0f -> Vec2(tileSize.x, Affine.round(tileSize.x / ratio))
            else -> tileSize
        }
    }

    fun text(element: ThemeElement, screen: EsdeScreen, assets: EsdeAssets, defaultZIndex: Float, value: String?): TextNode? {
        if (element.bool("visible") == false) {
            return null
        }
        val size = element.pair("size")?.let(screen::denormalize)
        val hasSize = size != null && size.x != 0f && size.y != 0f
        val maxHeight = if (hasSize) size!!.y * 2f else 0f
        var fontSize = element.float("fontSize")?.let { (it * screen.fontReference).coerceIn(screen.fontReference * 0.001f, screen.fontReference * 1.5f) }
            ?: screen.mediumFont
        if (maxHeight != 0f && fontSize > maxHeight) {
            fontSize = maxHeight
        }
        val letterCase = CarouselConfig.letterCase(element.string("letterCase"), LetterCase.NONE)
        val backgroundColor = element.color("backgroundColor")
        return TextNode(
            zIndex = element.float("zIndex") ?: defaultZIndex,
            stationary = stationaryOf(element.string("stationary")),
            renderDuringTransitions = false,
            pos = element.pair("pos")?.let(screen::denormalize) ?: Vec2.Zero,
            sizeSpec = size,
            origin = element.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
            rotation = element.float("rotation") ?: 0f,
            rotationOrigin = element.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
            text = value ?: element.string("text").orEmpty(),
            systemdata = element.string("systemdata"),
            font = assets.font(element.path("fontPath")),
            fontSize = fontSize,
            lineSpacing = element.float("lineSpacing")?.coerceIn(0.5f, 3f) ?: 1.5f,
            color = element.color("color") ?: 0x000000FF,
            backgroundColor = backgroundColor,
            backgroundMargins = element.pair("backgroundMargins")?.clamp(0f, 0.5f)?.times(screen.width) ?: Vec2.Zero,
            backgroundCornerRadius = (element.float("backgroundCornerRadius") ?: 0f).coerceIn(0f, 0.5f) * screen.width,
            horizontalAlignment = when (element.string("horizontalAlignment")) {
                "center" -> HAlign.CENTER
                "right" -> HAlign.RIGHT
                else -> HAlign.LEFT
            },
            verticalAlignment = when (element.string("verticalAlignment")) {
                "top" -> VAlign.TOP
                "bottom" -> VAlign.BOTTOM
                else -> VAlign.CENTER
            },
            letterCase = letterCase,
            opacity = element.float("opacity")?.coerceIn(0f, 1f) ?: 1f,
        )
    }
}
