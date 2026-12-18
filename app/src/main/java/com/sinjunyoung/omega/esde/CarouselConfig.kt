package com.sinjunyoung.omega.esde

enum class CarouselType { HORIZONTAL, VERTICAL, VERTICAL_WHEEL, HORIZONTAL_WHEEL }

enum class ItemStacking { CENTERED, ASCENDING, ASCENDING_RAISED, DESCENDING, DESCENDING_RAISED }

enum class HAlign { LEFT, CENTER, RIGHT }

enum class VAlign { TOP, CENTER, BOTTOM }

enum class ImageFit { CONTAIN, FILL, COVER }

enum class LetterCase { NONE, UPPERCASE, LOWERCASE, CAPITALIZE, UNDEFINED }

data class CarouselConfig(
    val type: CarouselType = CarouselType.HORIZONTAL,
    val pos: Vec2,
    val size: Vec2,
    val origin: Vec2 = Vec2.Zero,
    val zIndex: Float,
    val color: Long = 0xFFFFFFD8,
    val colorEnd: Long = 0xFFFFFFD8,
    val colorGradientHorizontal: Boolean = true,
    val maxItemCount: Float = 3f,
    val itemsBeforeCenter: Int = 8,
    val itemsAfterCenter: Int = 8,
    val itemStacking: ItemStacking = ItemStacking.CENTERED,
    val selectedItemMargins: Vec2 = Vec2.Zero,
    val selectedItemOffset: Vec2 = Vec2.Zero,
    val itemSize: Vec2,
    val itemScale: Float = 1.2f,
    val itemLinearScale: Vec2 = Vec2.Zero,
    val itemLinearSpacing: Vec2 = Vec2.Zero,
    val itemRotation: Float = 7.5f,
    val itemRotationOrigin: Vec2 = Vec2(-3f, 0.5f),
    val itemAxisHorizontal: Boolean = false,
    val itemAxisRotation: Float = 0f,
    val linearInterpolation: Boolean = true,
    val imageFit: ImageFit = ImageFit.CONTAIN,
    val imageCropPos: Vec2 = Vec2(0.5f, 0.5f),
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
    val itemDiagonalOffset: Float = 0f,
    val instantItemTransitions: Boolean = false,
    val itemHorizontalAlignment: HAlign = HAlign.CENTER,
    val itemVerticalAlignment: VAlign = VAlign.CENTER,
    val wheelHorizontalAlignment: HAlign = HAlign.CENTER,
    val wheelVerticalAlignment: VAlign = VAlign.CENTER,
    val horizontalOffset: Float = 0f,
    val verticalOffset: Float = 0f,
    val reflections: Boolean = false,
    val reflectionsOpacity: Float = 0.5f,
    val reflectionsFalloff: Float = 1f,
    val unfocusedItemOpacity: Float = 0.5f,
    val unfocusedItemSaturation: Float = 1f,
    val hasUnfocusedItemSaturation: Boolean = false,
    val unfocusedItemDimming: Float = 1f,
    val fastScrolling: Boolean = false,
    val fontPath: String? = null,
    val fontSize: Float,
    val textRelativeScale: Float = 1f,
    val textBackgroundCornerRadius: Float = 0f,
    val textColor: Long = 0x000000FF,
    val textBackgroundColor: Long = 0xFFFFFF00,
    val textSelectedColor: Long = 0x000000FF,
    val textSelectedBackgroundColor: Long = 0xFFFFFF00,
    val hasTextSelectedColor: Boolean = false,
    val letterCase: LetterCase = LetterCase.NONE,
    val letterCaseAutoCollections: LetterCase = LetterCase.UNDEFINED,
    val letterCaseCustomCollections: LetterCase = LetterCase.UNDEFINED,
    val lineSpacing: Float = 1.5f,
    val fadeAbovePrimary: Boolean = false,
    val staticImage: String? = null,
    val defaultImage: String? = null,
    val text: String? = null,
) {
    val isWheel: Boolean get() = type == CarouselType.VERTICAL_WHEEL || type == CarouselType.HORIZONTAL_WHEEL

    val scaledItemSize: Vec2 get() = Vec2(Affine.round(itemSize.x * maxOf(itemScale, 1f)), Affine.round(itemSize.y * maxOf(itemScale, 1f)))

    companion object {
        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float, defaultZIndex: Float = 50f): CarouselConfig {
            val base = CarouselConfig(
                pos = Vec2(0f, screenHeight * 0.38378f),
                size = Vec2(screenWidth, screenHeight * 0.23240f),
                zIndex = defaultZIndex,
                itemSize = Vec2(screenWidth * 0.25f, screenHeight * 0.155f),
                fontSize = 0.085f * minOf(screenWidth, screenHeight),
            )
            element ?: return base
            val e = element
            val type = when (e.string("type")) {
                null, "horizontal" -> CarouselType.HORIZONTAL
                "horizontalWheel" -> CarouselType.HORIZONTAL_WHEEL
                "vertical" -> CarouselType.VERTICAL
                "verticalWheel" -> CarouselType.VERTICAL_WHEEL
                else -> CarouselType.HORIZONTAL
            }
            val color = e.color("color") ?: base.color
            val colorEnd = e.color("colorEnd") ?: color
            val itemScale = e.float("itemScale")?.coerceIn(0.2f, 3f) ?: base.itemScale
            val scaleForRadius = if (itemScale >= 1f) itemScale else 1f
            val axisMargin = if (type == CarouselType.HORIZONTAL) screenWidth else screenHeight
            val linear = type == CarouselType.HORIZONTAL || type == CarouselType.VERTICAL
            val imageColor = e.color("imageColor") ?: 0xFFFFFFFF
            val imageColorEnd = e.color("imageColorEnd") ?: imageColor
            val imageSelectedColor = e.color("imageSelectedColor") ?: 0xFFFFFFFF
            val imageSelectedColorEnd = e.color("imageSelectedColorEnd") ?: imageSelectedColor
            val textColor = e.color("textColor") ?: base.textColor
            val textBackgroundColor = e.color("textBackgroundColor") ?: base.textBackgroundColor
            val fontReference = if (screenHeight > screenWidth) screenWidth else screenHeight
            val fontSize = e.float("fontSize")?.let { (it * fontReference).coerceIn(fontReference * 0.001f, fontReference * 1.5f) * (if (itemScale >= 1f) itemScale else 1f) } ?: base.fontSize
            val imageFit = when (e.string("imageFit")) {
                "fill" -> ImageFit.FILL
                "cover" -> ImageFit.COVER
                else -> ImageFit.CONTAIN
            }
            val sizeRaw = e.pair("size")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: base.size
            return base.copy(
                type = type,
                pos = e.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: base.pos,
                size = Vec2(sizeRaw.x.coerceIn(screenWidth * 0.05f, screenWidth * 2f), sizeRaw.y.coerceIn(screenHeight * 0.05f, screenHeight * 2f)),
                origin = e.pair("origin")?.clamp(0f, 1f) ?: base.origin,
                zIndex = e.float("zIndex") ?: defaultZIndex,
                color = color,
                colorEnd = colorEnd,
                colorGradientHorizontal = e.string("gradientType") != "vertical",
                maxItemCount = e.float("maxItemCount")?.coerceIn(0.5f, 30f) ?: base.maxItemCount,
                itemsBeforeCenter = e.uint("itemsBeforeCenter")?.toInt()?.coerceIn(0, 20) ?: base.itemsBeforeCenter,
                itemsAfterCenter = e.uint("itemsAfterCenter")?.toInt()?.coerceIn(0, 20) ?: base.itemsAfterCenter,
                itemStacking = when (e.string("itemStacking")) {
                    "ascending" -> ItemStacking.ASCENDING
                    "ascendingRaised" -> ItemStacking.ASCENDING_RAISED
                    "descending" -> ItemStacking.DESCENDING
                    "descendingRaised" -> ItemStacking.DESCENDING_RAISED
                    else -> ItemStacking.CENTERED
                },
                selectedItemMargins = if (linear) e.pair("selectedItemMargins")?.clamp(-1f, 1f)?.times(axisMargin) ?: Vec2.Zero else Vec2.Zero,
                selectedItemOffset = if (linear) e.pair("selectedItemOffset")?.clamp(-1f, 1f)?.times(axisMargin) ?: Vec2.Zero else Vec2.Zero,
                itemSize = e.pair("itemSize")?.clamp(0.05f, 1f)?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: base.itemSize,
                itemScale = itemScale,
                itemLinearScale = e.pair("itemLinearScale")?.clamp(-0.5f, 1f) ?: Vec2.Zero,
                itemLinearSpacing = e.pair("itemLinearSpacing")?.clamp(-0.5f, 1f) ?: Vec2.Zero,
                itemRotation = e.float("itemRotation") ?: base.itemRotation,
                itemRotationOrigin = e.pair("itemRotationOrigin") ?: base.itemRotationOrigin,
                itemAxisHorizontal = e.bool("itemAxisHorizontal") == true,
                itemAxisRotation = e.float("itemAxisRotation") ?: 0f,
                linearInterpolation = e.string("imageInterpolation") != "nearest",
                imageFit = imageFit,
                imageCropPos = if (imageFit == ImageFit.COVER) e.pair("imageCropPos")?.clamp(0f, 1f) ?: base.imageCropPos else base.imageCropPos,
                imageCornerRadius = e.float("imageCornerRadius")?.let { it.coerceIn(0f, 0.5f) * scaleForRadius * screenWidth } ?: 0f,
                imageColor = imageColor,
                imageColorEnd = imageColorEnd,
                imageGradientHorizontal = e.string("imageGradientType") != "vertical",
                imageSelectedColor = imageSelectedColor,
                imageSelectedColorEnd = imageSelectedColorEnd,
                imageSelectedGradientHorizontal = e.string("imageSelectedGradientType") != "vertical",
                hasImageSelectedColor = e.has("imageSelectedColor") || e.has("imageSelectedColorEnd"),
                imageBrightness = e.float("imageBrightness")?.coerceIn(-2f, 2f) ?: 0f,
                imageSaturation = e.float("imageSaturation")?.coerceIn(0f, 1f) ?: 1f,
                itemDiagonalOffset = if (linear) e.float("itemDiagonalOffset")?.coerceIn(-0.5f, 0.5f)?.let { it * (if (type == CarouselType.HORIZONTAL) screenHeight else screenWidth) } ?: 0f else 0f,
                instantItemTransitions = e.string("itemTransitions") == "instant",
                itemHorizontalAlignment = if (type != CarouselType.HORIZONTAL && type != CarouselType.HORIZONTAL_WHEEL) hAlign(e.string("itemHorizontalAlignment")) else HAlign.CENTER,
                itemVerticalAlignment = if (type != CarouselType.VERTICAL) vAlign(e.string("itemVerticalAlignment")) else VAlign.CENTER,
                wheelHorizontalAlignment = if (type == CarouselType.VERTICAL_WHEEL) hAlign(e.string("wheelHorizontalAlignment")) else HAlign.CENTER,
                wheelVerticalAlignment = if (type == CarouselType.HORIZONTAL_WHEEL) vAlign(e.string("wheelVerticalAlignment")) else VAlign.CENTER,
                horizontalOffset = e.float("horizontalOffset")?.coerceIn(-1f, 1f) ?: 0f,
                verticalOffset = e.float("verticalOffset")?.coerceIn(-1f, 1f) ?: 0f,
                reflections = type == CarouselType.HORIZONTAL && e.bool("reflections") == true,
                reflectionsOpacity = e.float("reflectionsOpacity")?.coerceIn(0.1f, 1f) ?: base.reflectionsOpacity,
                reflectionsFalloff = e.float("reflectionsFalloff")?.coerceIn(0f, 10f) ?: base.reflectionsFalloff,
                unfocusedItemOpacity = e.float("unfocusedItemOpacity")?.coerceIn(0.1f, 1f) ?: base.unfocusedItemOpacity,
                unfocusedItemSaturation = e.float("unfocusedItemSaturation")?.coerceIn(0f, 1f) ?: 1f,
                hasUnfocusedItemSaturation = e.has("unfocusedItemSaturation"),
                unfocusedItemDimming = e.float("unfocusedItemDimming")?.coerceIn(0f, 1f) ?: 1f,
                fastScrolling = e.bool("fastScrolling") == true,
                fontPath = e.path("fontPath"),
                fontSize = fontSize,
                textRelativeScale = e.float("textRelativeScale")?.coerceIn(0.2f, 1f) ?: 1f,
                textBackgroundCornerRadius = e.float("textBackgroundCornerRadius")?.let { it.coerceIn(0f, 0.5f) * scaleForRadius * screenWidth } ?: 0f,
                textColor = textColor,
                textBackgroundColor = textBackgroundColor,
                textSelectedColor = e.color("textSelectedColor") ?: textColor,
                textSelectedBackgroundColor = e.color("textSelectedBackgroundColor") ?: textBackgroundColor,
                hasTextSelectedColor = e.has("textSelectedColor") || e.has("textSelectedBackgroundColor"),
                letterCase = letterCase(e.string("letterCase"), LetterCase.NONE),
                letterCaseAutoCollections = letterCase(e.string("letterCaseAutoCollections"), LetterCase.UNDEFINED),
                letterCaseCustomCollections = letterCase(e.string("letterCaseCustomCollections"), LetterCase.UNDEFINED),
                lineSpacing = e.float("lineSpacing")?.coerceIn(0.5f, 3f) ?: base.lineSpacing,
                fadeAbovePrimary = e.bool("fadeAbovePrimary") == true,
                staticImage = e.path("staticImage"),
                defaultImage = e.path("defaultImage"),
                text = e.string("text"),
            )
        }

        fun hAlign(value: String?): HAlign = when (value) {
            "left" -> HAlign.LEFT
            "right" -> HAlign.RIGHT
            else -> HAlign.CENTER
        }

        fun vAlign(value: String?): VAlign = when (value) {
            "top" -> VAlign.TOP
            "bottom" -> VAlign.BOTTOM
            else -> VAlign.CENTER
        }

        fun letterCase(value: String?, fallback: LetterCase): LetterCase = when (value) {
            "uppercase" -> LetterCase.UPPERCASE
            "lowercase" -> LetterCase.LOWERCASE
            "capitalize" -> LetterCase.CAPITALIZE
            "none" -> LetterCase.NONE
            else -> fallback
        }
    }
}
