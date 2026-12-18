package com.sinjunyoung.omega.esde

import kotlin.math.floor

enum class Indicators { SYMBOLS, ASCII, NONE }

data class TextListConfig(
    val pos: Vec2,
    val size: Vec2,
    val origin: Vec2 = Vec2.Zero,
    val zIndex: Float,
    val selectorWidth: Float,
    val selectorHeight: Float,
    val selectorHorizontalOffset: Float = 0f,
    val selectorVerticalOffset: Float = 0f,
    val selectorColor: Long = 0x333333FF,
    val selectorColorEnd: Long = 0x333333FF,
    val selectorGradientHorizontal: Boolean = true,
    val selectorImagePath: String? = null,
    val selectorImageTile: Boolean = false,
    val primaryColor: Long = 0x0000FFFF,
    val secondaryColor: Long = 0x00FF00FF,
    val selectedColor: Long = 0x0000FFFF,
    val selectedSecondaryColor: Long = 0x00FF00FF,
    val selectedBackgroundColor: Long = 0x00000000,
    val selectedSecondaryBackgroundColor: Long = 0x00000000,
    val selectedBackgroundMargins: Vec2 = Vec2.Zero,
    val selectedBackgroundCornerRadius: Float = 0f,
    val horizontalScrolling: Boolean = true,
    val horizontalScrollSpeed: Float = 1f,
    val horizontalScrollDelay: Float = 3000f,
    val horizontalScrollGap: Float = 1.5f,
    val alignment: HAlign = HAlign.LEFT,
    val horizontalMargin: Float = 0f,
    val letterCase: LetterCase = LetterCase.NONE,
    val letterCaseAutoCollections: LetterCase = LetterCase.UNDEFINED,
    val letterCaseCustomCollections: LetterCase = LetterCase.UNDEFINED,
    val lineSpacing: Float = 1.5f,
    val fontPath: String? = null,
    val fontSize: Float,
    val indicators: Indicators = Indicators.SYMBOLS,
    val collectionIndicators: Indicators = Indicators.SYMBOLS,
    val systemNameSuffix: Boolean = true,
    val letterCaseSystemNameSuffix: LetterCase = LetterCase.UPPERCASE,
    val fadeAbovePrimary: Boolean = false,
) {
    val entrySize: Float get() = fontSize * lineSpacing

    val textHeight: Float get() = fontSize * 1.5f

    val textWidth: Float get() = size.x - horizontalMargin * 2f

    fun screenCount(): Int {
        val lineSpacingHeight = fontSize * lineSpacing - fontSize
        return floor((size.y + lineSpacingHeight / 2f) / entrySize).toInt()
    }

    fun startEntry(cursor: Int, count: Int): Int {
        val screenCount = screenCount()
        if (count < screenCount) {
            return 0
        }
        var start = cursor - screenCount / 2
        if (start < 0) {
            start = 0
        }
        if (start >= count - screenCount) {
            start = count - screenCount
        }
        return start
    }

    fun entryX(textWidth: Float): Float {
        val x = when (alignment) {
            HAlign.LEFT -> horizontalMargin
            HAlign.CENTER -> (size.x - textWidth) / 2f
            HAlign.RIGHT -> size.x - textWidth - horizontalMargin
        }
        return if (alignment != HAlign.LEFT && x < horizontalMargin) horizontalMargin else x
    }

    fun clipLeft(): Float {
        val offset = when {
            alignment == HAlign.LEFT && selectorHorizontalOffset < 0f -> selectorHorizontalOffset
            alignment == HAlign.RIGHT && selectorHorizontalOffset > 0f -> selectorHorizontalOffset
            else -> 0f
        }
        return offset + horizontalMargin - selectedBackgroundMargins.x
    }

    fun clipWidth(): Float = size.x - horizontalMargin * 2f + selectedBackgroundMargins.x + selectedBackgroundMargins.y

    companion object {
        fun from(element: ThemeElement?, screenWidth: Float, screenHeight: Float, defaultZIndex: Float = 50f): TextListConfig {
            val mediumFixed = 0.045f * minOf(screenWidth, screenHeight)
            val e = element
            val fontReference = if (screenHeight > screenWidth) screenWidth else screenHeight
            val fontSize = e?.float("fontSize")?.let { (it * fontReference).coerceIn(fontReference * 0.001f, fontReference * 1.5f) } ?: mediumFixed
            val rawSize = e?.pair("size")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(screenWidth, screenHeight * 0.8f)
            val size = Vec2(rawSize.x.coerceIn(screenWidth * 0.05f, screenWidth), rawSize.y.coerceIn(screenHeight * 0.05f, screenHeight))
            val primaryColor = e?.color("primaryColor") ?: 0x0000FFFF
            val selectedColor = e?.color("selectedColor") ?: primaryColor
            val selectedBackgroundColor = e?.color("selectedBackgroundColor") ?: 0x00000000
            val selectorColor = e?.color("selectorColor") ?: 0x333333FF
            return TextListConfig(
                pos = e?.pair("pos")?.let { Vec2(it.x * screenWidth, it.y * screenHeight) } ?: Vec2(0f, screenHeight * 0.1f),
                size = size,
                origin = e?.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
                zIndex = e?.float("zIndex") ?: defaultZIndex,
                selectorWidth = e?.float("selectorWidth")?.let { it.coerceIn(0f, 1f) * screenWidth } ?: size.x,
                selectorHeight = e?.float("selectorHeight")?.let { it.coerceIn(0f, 1f) * screenHeight } ?: fontSize * 1.5f,
                selectorHorizontalOffset = e?.float("selectorHorizontalOffset")?.let { it.coerceIn(-1f, 1f) * screenWidth } ?: 0f,
                selectorVerticalOffset = e?.float("selectorVerticalOffset")?.let { it.coerceIn(-1f, 1f) * screenHeight } ?: 0f,
                selectorColor = selectorColor,
                selectorColorEnd = e?.color("selectorColorEnd") ?: selectorColor,
                selectorGradientHorizontal = e?.string("selectorGradientType") != "vertical",
                selectorImagePath = e?.path("selectorImagePath"),
                selectorImageTile = e?.bool("selectorImageTile") == true,
                primaryColor = primaryColor,
                secondaryColor = e?.color("secondaryColor") ?: 0x00FF00FF,
                selectedColor = selectedColor,
                selectedSecondaryColor = e?.color("selectedSecondaryColor") ?: selectedColor,
                selectedBackgroundColor = selectedBackgroundColor,
                selectedSecondaryBackgroundColor = e?.color("selectedSecondaryBackgroundColor") ?: selectedBackgroundColor,
                selectedBackgroundMargins = e?.pair("selectedBackgroundMargins")?.clamp(0f, 0.5f)?.times(screenWidth) ?: Vec2.Zero,
                selectedBackgroundCornerRadius = e?.float("selectedBackgroundCornerRadius")?.let { it.coerceIn(0f, 0.5f) * screenWidth } ?: 0f,
                horizontalScrolling = e?.bool("textHorizontalScrolling") ?: true,
                horizontalScrollSpeed = e?.float("textHorizontalScrollSpeed")?.coerceIn(0.1f, 10f) ?: 1f,
                horizontalScrollDelay = e?.float("textHorizontalScrollDelay")?.let { it.coerceIn(0f, 10f) * 1000f } ?: 3000f,
                horizontalScrollGap = e?.float("textHorizontalScrollGap")?.coerceIn(0.1f, 5f) ?: 1.5f,
                alignment = when (e?.string("horizontalAlignment")) {
                    "center" -> HAlign.CENTER
                    "right" -> HAlign.RIGHT
                    else -> HAlign.LEFT
                },
                horizontalMargin = (e?.float("horizontalMargin") ?: 0f) * screenWidth,
                letterCase = CarouselConfig.letterCase(e?.string("letterCase")?.takeIf { it != "none" }, LetterCase.NONE),
                letterCaseAutoCollections = CarouselConfig.letterCase(e?.string("letterCaseAutoCollections"), LetterCase.UNDEFINED),
                letterCaseCustomCollections = CarouselConfig.letterCase(e?.string("letterCaseCustomCollections"), LetterCase.UNDEFINED),
                lineSpacing = e?.float("lineSpacing")?.coerceIn(0.5f, 3f) ?: 1.5f,
                fontPath = e?.path("fontPath"),
                fontSize = fontSize,
                indicators = when (e?.string("indicators")) {
                    "ascii" -> Indicators.ASCII
                    "none" -> Indicators.NONE
                    else -> Indicators.SYMBOLS
                },
                collectionIndicators = if (e?.string("collectionIndicators") == "ascii") Indicators.ASCII else Indicators.SYMBOLS,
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
