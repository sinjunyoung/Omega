package com.sinjunyoung.omega.esde

import kotlin.math.ceil
import kotlin.math.floor

enum class SelectorLayer { TOP, MIDDLE, BOTTOM }

data class GridConfig(
    val pos: Vec2,
    val size: Vec2,
    val origin: Vec2 = Vec2.Zero,
    val zIndex: Float,
    val imageTypes: List<String> = emptyList(),
    val defaultImage: String? = null,
    val defaultFolderImage: String? = null,
    val itemSize: Vec2,
    val itemScale: Float = 1.05f,
    val itemSpacing: Vec2,
    val scaleInwards: Boolean = false,
    val fractionalRows: Boolean = false,
    val instantItemTransitions: Boolean = false,
    val instantRowTransitions: Boolean = false,
    val unfocusedItemOpacity: Float = 1f,
    val unfocusedItemSaturation: Float = 1f,
    val hasUnfocusedItemSaturation: Boolean = false,
    val unfocusedItemDimming: Float = 1f,
    val imageFit: ImageFit = ImageFit.CONTAIN,
    val imageCropPos: Vec2 = Vec2(0.5f, 0.5f),
    val linearInterpolation: Boolean = true,
    val imageRelativeScale: Float = 1f,
    val imageCornerRadius: Float = 0f,
    val imageColor: Long = 0xFFFFFFFF,
    val imageColorEnd: Long = 0xFFFFFFFF,
    val imageGradientHorizontal: Boolean = true,
    val imageSelectedColor: Long = 0xFFFFFFFF,
    val imageSelectedColorEnd: Long = 0xFFFFFFFF,
    val imageSelectedGradientHorizontal: Boolean = true,
    val hasImageSelectedColor: Boolean = false,
    val imageBrightness: Float = 0f,
    val imageSaturation: Float = 1f,
    val backgroundImage: String? = null,
    val backgroundRelativeScale: Float = 1f,
    val backgroundCornerRadius: Float = 0f,
    val backgroundColor: Long = 0xFFFFFFFF,
    val backgroundColorEnd: Long = 0xFFFFFFFF,
    val backgroundGradientHorizontal: Boolean = true,
    val hasBackgroundColor: Boolean = false,
    val selectorImage: String? = null,
    val selectorRelativeScale: Float = 1f,
    val selectorLayer: SelectorLayer = SelectorLayer.TOP,
    val selectorCornerRadius: Float = 0f,
    val selectorColor: Long = 0xFFFFFFFF,
    val selectorColorEnd: Long = 0xFFFFFFFF,
    val selectorGradientHorizontal: Boolean = true,
    val hasSelectorColor: Boolean = false,
    val textRelativeScale: Float = 1f,
    val textBackgroundCornerRadius: Float = 0f,
    val textColor: Long = 0x000000FF,
    val textBackgroundColor: Long = 0xFFFFFF00,
    val textSelectedColor: Long = 0x000000FF,
    val textSelectedBackgroundColor: Long = 0xFFFFFF00,
    val hasTextSelectedColor: Boolean = false,
    val textHorizontalScrolling: Boolean = false,
    val textHorizontalScrollSpeed: Float = 1f,
    val textHorizontalScrollDelay: Float = 3000f,
    val textHorizontalScrollGap: Float = 1.5f,
    val fontPath: String? = null,
    val fontSize: Float,
    val letterCase: LetterCase = LetterCase.NONE,
    val letterCaseAutoCollections: LetterCase = LetterCase.UNDEFINED,
    val letterCaseCustomCollections: LetterCase = LetterCase.UNDEFINED,
    val lineSpacing: Float = 1.5f,
    val systemNameSuffix: Boolean = true,
    val letterCaseSystemNameSuffix: LetterCase = LetterCase.UPPERCASE,
    val fadeAbovePrimary: Boolean = false,
) {
    val horizontalMargin: Float get() = if (itemScale < 1f) 0f else (itemSize.x * (if (scaleInwards) 1f else itemScale) - itemSize.x) / 2f

    val verticalMargin: Float get() = if (itemScale < 1f) 0f else (itemSize.y * (if (scaleInwards) 1f else itemScale) - itemSize.y) / 2f

    val imageSize: Vec2 get() = Vec2(Affine.round(itemSize.x * imageRelativeScale), Affine.round(itemSize.y * imageRelativeScale))

    companion object {
        private val supportedImageTypes = setOf("marquee", "cover", "backcover", "3dbox", "physicalmedia", "screenshot", "titlescreen", "miximage", "fanart", "none")

        fun imageTypes(value: String?, max: Int = 2): List<String> {
            value ?: return emptyList()
            val types = value.split(' ', '\t', '\r', '\n', ',').filter { it.isNotEmpty() }.take(max)
            if (types.any { it !in supportedImageTypes }) {
                return emptyList()
            }
            if (types.size == 2 && types[0] == types[1]) {
                return emptyList()
            }
            return types
        }

        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float, defaultZIndex: Float = 50f): GridConfig {
            val e = element
            val vertical = screenHeight > screenWidth
            var itemSize = Vec2(screenWidth * 0.15f, screenHeight * 0.25f)
            e?.pair("itemSize")?.let { raw ->
                if (!(raw.x == -1f && raw.y == -1f)) {
                    itemSize = when {
                        raw.x == -1f -> {
                            val y = raw.y.coerceIn(0.05f, 1f) * (if (vertical) screenWidth else screenHeight)
                            Vec2(y, y)
                        }
                        raw.y == -1f -> {
                            val x = raw.x.coerceIn(0.05f, 1f) * screenWidth
                            Vec2(x, x)
                        }
                        else -> Vec2(raw.x.coerceIn(0.05f, 1f) * screenWidth, raw.y.coerceIn(0.05f, 1f) * screenHeight)
                    }
                }
            }
            val itemScale = e?.float("itemScale")?.coerceIn(0.5f, 2f) ?: 1.05f
            val scaleForRadius = if (itemScale >= 1f) itemScale else 1f
            val itemSpacing = e?.pair("itemSpacing")?.let { raw ->
                when {
                    raw.x == -1f && raw.y == -1f -> Vec2.Zero
                    raw.x == -1f -> {
                        val y = raw.y.coerceIn(0f, 0.1f) * screenHeight
                        Vec2(y, y)
                    }
                    raw.y == -1f -> {
                        val x = raw.x.coerceIn(0f, 0.1f) * screenWidth
                        Vec2(x, x)
                    }
                    else -> Vec2(raw.x.coerceIn(0f, 0.1f) * screenWidth, raw.y.coerceIn(0f, 0.1f) * screenHeight)
                }
            } ?: if (itemScale < 1f) {
                Vec2.Zero
            } else {
                Vec2((itemSize.x * itemScale - itemSize.x) / 2f, (itemSize.y * itemScale - itemSize.y) / 2f)
            }
            val imageFit = when (e?.string("imageFit")) {
                "fill" -> ImageFit.FILL
                "cover" -> ImageFit.COVER
                else -> ImageFit.CONTAIN
            }
            val imageColor = e?.color("imageColor") ?: 0xFFFFFFFF
            val imageColorEnd = e?.color("imageColorEnd") ?: imageColor
            val imageSelectedColor = e?.color("imageSelectedColor") ?: imageColor
            val imageSelectedColorEnd = e?.color("imageSelectedColorEnd") ?: (if (e?.has("imageSelectedColor") == true) imageSelectedColor else imageColorEnd)
            val backgroundColor = e?.color("backgroundColor") ?: 0xFFFFFFFF
            val selectorColor = e?.color("selectorColor") ?: 0xFFFFFFFF
            val textColor = e?.color("textColor") ?: 0x000000FF
            val textBackgroundColor = e?.color("textBackgroundColor") ?: 0xFFFFFF00
            val fontReference = if (vertical) screenWidth else screenHeight
            val rawSize = e?.pair("size")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(screenWidth, screenHeight * 0.8f)
            val radius: (String) -> Float = { name -> e?.float(name)?.let { it.coerceIn(0f, 0.5f) * scaleForRadius * screenWidth } ?: 0f }
            return GridConfig(
                pos = e?.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(0f, screenHeight * 0.1f),
                size = Vec2(rawSize.x.coerceIn(screenWidth * 0.05f, screenWidth), rawSize.y.coerceIn(screenHeight * 0.05f, screenHeight)),
                origin = e?.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
                zIndex = e?.float("zIndex") ?: defaultZIndex,
                imageTypes = imageTypes(e?.string("imageType")),
                defaultImage = e?.path("defaultImage"),
                defaultFolderImage = e?.path("defaultFolderImage"),
                itemSize = itemSize,
                itemScale = itemScale,
                itemSpacing = itemSpacing,
                scaleInwards = itemScale > 1f && e?.bool("scaleInwards") == true,
                fractionalRows = e?.bool("fractionalRows") == true,
                instantItemTransitions = e?.string("itemTransitions") == "instant",
                instantRowTransitions = e?.string("rowTransitions") == "instant",
                unfocusedItemOpacity = e?.float("unfocusedItemOpacity")?.coerceIn(0.1f, 1f) ?: 1f,
                unfocusedItemSaturation = e?.float("unfocusedItemSaturation")?.coerceIn(0f, 1f) ?: 1f,
                hasUnfocusedItemSaturation = e?.has("unfocusedItemSaturation") == true,
                unfocusedItemDimming = e?.float("unfocusedItemDimming")?.coerceIn(0f, 1f) ?: 1f,
                imageFit = imageFit,
                imageCropPos = if (imageFit == ImageFit.COVER) e?.pair("imageCropPos")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f) else Vec2(0.5f, 0.5f),
                linearInterpolation = e?.string("imageInterpolation") != "nearest",
                imageRelativeScale = e?.float("imageRelativeScale")?.coerceIn(0.2f, 1f) ?: 1f,
                imageCornerRadius = radius("imageCornerRadius"),
                imageColor = imageColor,
                imageColorEnd = imageColorEnd,
                imageGradientHorizontal = e?.string("imageGradientType") != "vertical",
                imageSelectedColor = imageSelectedColor,
                imageSelectedColorEnd = imageSelectedColorEnd,
                imageSelectedGradientHorizontal = e?.string("imageSelectedGradientType") != "vertical",
                hasImageSelectedColor = e?.has("imageSelectedColor") == true || e?.has("imageSelectedColorEnd") == true,
                imageBrightness = e?.float("imageBrightness")?.coerceIn(-2f, 2f) ?: 0f,
                imageSaturation = e?.float("imageSaturation")?.coerceIn(0f, 1f) ?: 1f,
                backgroundImage = e?.path("backgroundImage"),
                backgroundRelativeScale = e?.float("backgroundRelativeScale")?.coerceIn(0.2f, 1f) ?: 1f,
                backgroundCornerRadius = radius("backgroundCornerRadius"),
                backgroundColor = backgroundColor,
                backgroundColorEnd = e?.color("backgroundColorEnd") ?: backgroundColor,
                backgroundGradientHorizontal = e?.string("backgroundGradientType") != "vertical",
                hasBackgroundColor = e?.has("backgroundColor") == true,
                selectorImage = e?.path("selectorImage"),
                selectorRelativeScale = e?.float("selectorRelativeScale")?.coerceIn(0.2f, 1f) ?: 1f,
                selectorLayer = when (e?.string("selectorLayer")) {
                    "middle" -> SelectorLayer.MIDDLE
                    "bottom" -> SelectorLayer.BOTTOM
                    else -> SelectorLayer.TOP
                },
                selectorCornerRadius = radius("selectorCornerRadius"),
                selectorColor = selectorColor,
                selectorColorEnd = e?.color("selectorColorEnd") ?: selectorColor,
                selectorGradientHorizontal = e?.string("selectorGradientType") != "vertical",
                hasSelectorColor = e?.has("selectorColor") == true,
                textRelativeScale = e?.float("textRelativeScale")?.coerceIn(0.2f, 1f) ?: 1f,
                textBackgroundCornerRadius = radius("textBackgroundCornerRadius"),
                textColor = textColor,
                textBackgroundColor = textBackgroundColor,
                textSelectedColor = e?.color("textSelectedColor") ?: textColor,
                textSelectedBackgroundColor = e?.color("textSelectedBackgroundColor") ?: textBackgroundColor,
                hasTextSelectedColor = e?.has("textSelectedColor") == true || e?.has("textSelectedBackgroundColor") == true,
                textHorizontalScrolling = e?.bool("textHorizontalScrolling") == true,
                textHorizontalScrollSpeed = e?.float("textHorizontalScrollSpeed")?.coerceIn(0.1f, 10f) ?: 1f,
                textHorizontalScrollDelay = e?.float("textHorizontalScrollDelay")?.let { it.coerceIn(0f, 10f) * 1000f } ?: 3000f,
                textHorizontalScrollGap = e?.float("textHorizontalScrollGap")?.coerceIn(0.1f, 5f) ?: 1.5f,
                fontPath = e?.path("fontPath"),
                fontSize = e?.float("fontSize")?.let { (it * fontReference).coerceIn(fontReference * 0.001f, fontReference * 1.5f) }
                    ?: 0.045f * minOf(screenWidth, screenHeight),
                letterCase = CarouselConfig.letterCase(e?.string("letterCase")?.takeIf { it != "none" }, LetterCase.NONE),
                letterCaseAutoCollections = CarouselConfig.letterCase(e?.string("letterCaseAutoCollections"), LetterCase.UNDEFINED),
                letterCaseCustomCollections = CarouselConfig.letterCase(e?.string("letterCaseCustomCollections"), LetterCase.UNDEFINED),
                lineSpacing = e?.float("lineSpacing")?.coerceIn(0.5f, 3f) ?: 1.5f,
                systemNameSuffix = e?.bool("systemNameSuffix") ?: true,
                letterCaseSystemNameSuffix = when (e?.string("letterCaseSystemNameSuffix")) {
                    "lowercase" -> LetterCase.LOWERCASE
                    "capitalize" -> LetterCase.CAPITALIZE
                    else -> LetterCase.UPPERCASE
                },
                fadeAbovePrimary = e?.bool("fadeAbovePrimary") == true,
            )
        }
    }
}

class GridLayout(val config: GridConfig, val count: Int) {
    val columns: Int
    val rows: Int
    val visibleRows: Float

    init {
        val itemSize = config.itemSize
        var columnCount = 0
        var width = config.horizontalMargin * 2f
        while (true) {
            width += itemSize.x
            if (columnCount != 0) {
                width += config.itemSpacing.x
            }
            if (width > config.size.x) {
                break
            }
            columnCount++
        }
        columns = maxOf(1, columnCount)
        rows = if (count == 0) 0 else (count + columns - 1) / columns
        var visible = config.size.y / (itemSize.y + config.itemSpacing.y)
        visible -= (config.verticalMargin / config.size.y) * visible * 2f
        visible += (config.itemSpacing.y / config.size.y) * visible
        if (!config.fractionalRows) {
            visible = floor(visible)
        }
        if (visible == 0f) {
            visible = 1f
        }
        visibleRows = visible
    }

    fun center(index: Int): Vec2 {
        val column = index % columns
        val row = index / columns
        val itemSize = config.itemSize
        return Vec2(
            config.horizontalMargin + itemSize.x * column + itemSize.x * 0.5f + config.itemSpacing.x * column,
            config.verticalMargin + itemSize.y * row + itemSize.y * 0.5f + config.itemSpacing.y * row,
        )
    }

    fun endRow(cursor: Int): Float {
        val visible = visibleRows - 1f
        val row = (cursor / columns).toFloat()
        return if (row <= visible) 0f else row - visible
    }

    fun clipHeight(): Float =
        if (!config.fractionalRows && config.size.y > config.itemSize.y) {
            visibleRows * (config.itemSize.y + config.itemSpacing.y) + config.verticalMargin * 2f - config.itemSpacing.y
        } else {
            config.size.y
        }

    fun rowOffset(scrollPos: Float): Float = (config.itemSize.y + config.itemSpacing.y) * scrollPos

    fun renderRange(scrollPos: Float, animating: Boolean): IntRange {
        val currentRow = ceil(scrollPos).toInt()
        val visible = ceil(visibleRows).toInt()
        var start = 0
        var load = columns * visible
        if (currentRow > 0) {
            if (animating || config.itemSpacing.y <= config.verticalMargin) {
                load += columns
                start = (currentRow - 1) * columns
            } else {
                start = if (config.fractionalRows) (currentRow - 1) * columns else currentRow * columns
            }
            if (config.itemSpacing.y < config.verticalMargin && animating) {
                load += columns
                start = maxOf(0, start - columns)
            }
        }
        if (!config.fractionalRows && config.itemSpacing.y < config.verticalMargin) {
            load += columns
        }
        val end = minOf(count, start + load) - 1
        return start..end
    }

    fun offsetPos(center: Vec2, origin: Vec2, scale: Float, relativeScale: Float): Vec2 {
        val itemSize = config.itemSize
        val sizeX = itemSize.x * scale * relativeScale
        val sizeY = itemSize.y * scale * relativeScale
        var x = center.x - itemSize.x / 2f
        x -= (itemSize.x * scale - itemSize.x) * origin.x
        x += (itemSize.x * scale - sizeX) / 2f
        var y = center.y - itemSize.y / 2f
        y -= (itemSize.y * scale - itemSize.y) * origin.y
        y += (itemSize.y * scale - sizeY) / 2f
        return Vec2(x, y)
    }

    fun inwardsOrigin(index: Int): Vec2 {
        if (!config.scaleInwards) {
            return Vec2(0.5f, 0.5f)
        }
        var x = 0.5f
        var y = 0.5f
        val center = center(index)
        if (index < columns) {
            y = 0f
        }
        if (center.y + (config.itemSize.y / 2f) * config.itemScale > config.size.y) {
            y = 1f
        }
        if (index % columns == 0) {
            x = 0f
        }
        if (index % columns == columns - 1) {
            x = 1f
        }
        return Vec2(x, y)
    }
}
