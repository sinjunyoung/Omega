package com.sinjunyoung.omega.esde

enum class PropertyType {
    NORMALIZED_PAIR,
    PATH,
    STRING,
    COLOR,
    FLOAT,
    BOOLEAN,
    UNSIGNED_INTEGER,
}

object EsdeSpec {
    val views = listOf("all", "system", "gamelist")

    val mediaTypes = listOf("miximage", "marquee", "screenshot", "titlescreen", "cover", "backcover", "3dbox", "physicalmedia", "fanart", "video")

    val transitions = listOf("systemToSystem", "systemToGamelist", "gamelistToGamelist", "gamelistToSystem", "startupToSystem", "startupToGamelist")

    val transitionAnimations = listOf("builtin-instant", "builtin-slide", "builtin-fade")

    val fontSizes = listOf("medium", "large", "small", "x-large", "x-small")

    val aspectRatios: List<Pair<String, Float>> = listOf(
        "automatic" to 0f,
        "16:9" to 1.7777f,
        "16:9_vertical" to 0.5625f,
        "16:10" to 1.6f,
        "16:10_vertical" to 0.625f,
        "3:2" to 1.5f,
        "3:2_vertical" to 0.6667f,
        "4:3" to 1.3333f,
        "4:3_vertical" to 0.75f,
        "5:3" to 1.6667f,
        "5:3_vertical" to 0.6f,
        "5:4" to 1.25f,
        "5:4_vertical" to 0.8f,
        "8:7" to 1.1429f,
        "8:7_vertical" to 0.875f,
        "19.5:9" to 2.1667f,
        "19.5:9_vertical" to 0.4615f,
        "20:9" to 2.2222f,
        "20:9_vertical" to 0.45f,
        "21:9" to 2.3703f,
        "21:9_vertical" to 0.4219f,
        "32:9" to 3.5555f,
        "32:9_vertical" to 0.2813f,
        "1:1" to 1.0f,
    )

    val aspectRatioValues: Map<String, Float> = aspectRatios.filter { it.first != "automatic" }.toMap()

    val languages = listOf(
        "automatic", "en_US", "en_GB", "bs_BA", "ca_ES", "cs_CZ", "de_DE", "es_ES", "fr_FR", "hr_HR", "it_IT", "nl_NL",
        "pl_PL", "pt_BR", "pt_PT", "ro_RO", "ru_RU", "sr_RS", "sv_SE", "vi_VN", "ar_SA", "ja_JP", "ko_KR", "zh_CN", "zh_TW",
    )

    val propertyAttributes: Map<String, Map<String, String>> = mapOf(
        "badges" to mapOf("customBadgeIcon" to "badge", "customControllerIcon" to "controller"),
        "helpsystem" to mapOf("customButtonIcon" to "button"),
        "systemstatus" to mapOf("customIcon" to "icon"),
    )

    private const val P = "NORMALIZED_PAIR"

    val elements: Map<String, Map<String, PropertyType>> = mapOf(
        "carousel" to props(
            "pos" to P, "size" to P, "origin" to P, "type" to "STRING", "staticImage" to "PATH", "imageType" to "STRING",
            "defaultImage" to "PATH", "defaultFolderImage" to "PATH", "maxItemCount" to "FLOAT", "itemsBeforeCenter" to "UNSIGNED_INTEGER",
            "itemsAfterCenter" to "UNSIGNED_INTEGER", "itemStacking" to "STRING", "selectedItemMargins" to P, "selectedItemOffset" to P,
            "itemSize" to P, "itemScale" to "FLOAT", "itemLinearScale" to P, "itemLinearSpacing" to P, "itemRotation" to "FLOAT",
            "itemRotationOrigin" to P, "itemAxisHorizontal" to "BOOLEAN", "itemAxisRotation" to "FLOAT", "imageFit" to "STRING",
            "imageCropPos" to P, "imageInterpolation" to "STRING", "imageCornerRadius" to "FLOAT", "imageColor" to "COLOR",
            "imageColorEnd" to "COLOR", "imageGradientType" to "STRING", "imageSelectedColor" to "COLOR", "imageSelectedColorEnd" to "COLOR",
            "imageSelectedGradientType" to "STRING", "imageBrightness" to "FLOAT", "imageSaturation" to "FLOAT", "itemTransitions" to "STRING",
            "itemDiagonalOffset" to "FLOAT", "itemHorizontalAlignment" to "STRING", "itemVerticalAlignment" to "STRING",
            "wheelHorizontalAlignment" to "STRING", "wheelVerticalAlignment" to "STRING", "horizontalOffset" to "FLOAT",
            "verticalOffset" to "FLOAT", "reflections" to "BOOLEAN", "reflectionsOpacity" to "FLOAT", "reflectionsFalloff" to "FLOAT",
            "unfocusedItemOpacity" to "FLOAT", "unfocusedItemSaturation" to "FLOAT", "unfocusedItemDimming" to "FLOAT",
            "fastScrolling" to "BOOLEAN", "color" to "COLOR", "colorEnd" to "COLOR", "gradientType" to "STRING", "text" to "STRING",
            "textRelativeScale" to "FLOAT", "textBackgroundCornerRadius" to "FLOAT", "textColor" to "COLOR", "textBackgroundColor" to "COLOR",
            "textSelectedColor" to "COLOR", "textSelectedBackgroundColor" to "COLOR", "textHorizontalScrolling" to "BOOLEAN",
            "textHorizontalScrollSpeed" to "FLOAT", "textHorizontalScrollDelay" to "FLOAT", "textHorizontalScrollGap" to "FLOAT",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "letterCase" to "STRING", "letterCaseAutoCollections" to "STRING",
            "letterCaseCustomCollections" to "STRING", "lineSpacing" to "FLOAT", "systemNameSuffix" to "BOOLEAN",
            "letterCaseSystemNameSuffix" to "STRING", "fadeAbovePrimary" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "grid" to props(
            "pos" to P, "size" to P, "origin" to P, "staticImage" to "PATH", "imageType" to "STRING", "defaultImage" to "PATH",
            "defaultFolderImage" to "PATH", "itemSize" to P, "itemScale" to "FLOAT", "itemSpacing" to P, "scaleInwards" to "BOOLEAN",
            "fractionalRows" to "BOOLEAN", "itemTransitions" to "STRING", "rowTransitions" to "STRING", "unfocusedItemOpacity" to "FLOAT",
            "unfocusedItemSaturation" to "FLOAT", "unfocusedItemDimming" to "FLOAT", "imageFit" to "STRING", "imageCropPos" to P,
            "imageInterpolation" to "STRING", "imageRelativeScale" to "FLOAT", "imageCornerRadius" to "FLOAT", "imageColor" to "COLOR",
            "imageColorEnd" to "COLOR", "imageGradientType" to "STRING", "imageSelectedColor" to "COLOR", "imageSelectedColorEnd" to "COLOR",
            "imageSelectedGradientType" to "STRING", "imageBrightness" to "FLOAT", "imageSaturation" to "FLOAT", "backgroundImage" to "PATH",
            "backgroundRelativeScale" to "FLOAT", "backgroundCornerRadius" to "FLOAT", "backgroundColor" to "COLOR",
            "backgroundColorEnd" to "COLOR", "backgroundGradientType" to "STRING", "selectorImage" to "PATH",
            "selectorRelativeScale" to "FLOAT", "selectorCornerRadius" to "FLOAT", "selectorLayer" to "STRING", "selectorColor" to "COLOR",
            "selectorColorEnd" to "COLOR", "selectorGradientType" to "STRING", "text" to "STRING", "textRelativeScale" to "FLOAT",
            "textBackgroundCornerRadius" to "FLOAT", "textColor" to "COLOR", "textBackgroundColor" to "COLOR",
            "textSelectedColor" to "COLOR", "textSelectedBackgroundColor" to "COLOR", "textHorizontalScrolling" to "BOOLEAN",
            "textHorizontalScrollSpeed" to "FLOAT", "textHorizontalScrollDelay" to "FLOAT", "textHorizontalScrollGap" to "FLOAT",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "letterCase" to "STRING", "letterCaseAutoCollections" to "STRING",
            "letterCaseCustomCollections" to "STRING", "lineSpacing" to "FLOAT", "systemNameSuffix" to "BOOLEAN",
            "letterCaseSystemNameSuffix" to "STRING", "fadeAbovePrimary" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "textlist" to props(
            "pos" to P, "size" to P, "origin" to P, "selectorWidth" to "FLOAT", "selectorHeight" to "FLOAT",
            "selectorHorizontalOffset" to "FLOAT", "selectorVerticalOffset" to "FLOAT", "selectorColor" to "COLOR",
            "selectorColorEnd" to "COLOR", "selectorGradientType" to "STRING", "selectorImagePath" to "PATH",
            "selectorImageTile" to "BOOLEAN", "primaryColor" to "COLOR", "secondaryColor" to "COLOR", "selectedColor" to "COLOR",
            "selectedSecondaryColor" to "COLOR", "selectedBackgroundColor" to "COLOR", "selectedSecondaryBackgroundColor" to "COLOR",
            "selectedBackgroundMargins" to P, "selectedBackgroundCornerRadius" to "FLOAT", "textHorizontalScrolling" to "BOOLEAN",
            "textHorizontalScrollSpeed" to "FLOAT", "textHorizontalScrollDelay" to "FLOAT", "textHorizontalScrollGap" to "FLOAT",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "horizontalAlignment" to "STRING", "horizontalMargin" to "FLOAT",
            "letterCase" to "STRING", "letterCaseAutoCollections" to "STRING", "letterCaseCustomCollections" to "STRING",
            "lineSpacing" to "FLOAT", "indicators" to "STRING", "collectionIndicators" to "STRING", "systemNameSuffix" to "BOOLEAN",
            "letterCaseSystemNameSuffix" to "STRING", "fadeAbovePrimary" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "image" to props(
            "pos" to P, "size" to P, "maxSize" to P, "cropSize" to P, "cropPos" to P, "origin" to P, "rotation" to "FLOAT",
            "rotationOrigin" to P, "scaleFactor" to "FLOAT", "stationary" to "STRING", "renderDuringTransitions" to "BOOLEAN",
            "flipHorizontal" to "BOOLEAN", "flipVertical" to "BOOLEAN", "path" to "PATH", "gameOverridePath" to "PATH",
            "default" to "PATH", "imageType" to "STRING", "metadataElement" to "BOOLEAN", "gameselector" to "STRING",
            "gameselectorEntry" to "UNSIGNED_INTEGER", "tile" to "BOOLEAN", "tileSize" to P, "tileHorizontalAlignment" to "STRING",
            "tileVerticalAlignment" to "STRING", "interpolation" to "STRING", "mipmap" to "BOOLEAN", "cornerRadius" to "FLOAT",
            "color" to "COLOR", "colorEnd" to "COLOR", "gradientType" to "STRING", "scrollFadeIn" to "BOOLEAN", "brightness" to "FLOAT",
            "opacity" to "FLOAT", "saturation" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "video" to props(
            "pos" to P, "size" to P, "maxSize" to P, "cropSize" to P, "cropPos" to P, "imageSize" to P, "imageMaxSize" to P,
            "imageCropSize" to P, "imageCropPos" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P,
            "stationary" to "STRING", "path" to "PATH", "default" to "PATH", "defaultImage" to "PATH", "imageType" to "STRING",
            "metadataElement" to "BOOLEAN", "gameselector" to "STRING", "gameselectorEntry" to "UNSIGNED_INTEGER",
            "iterationCount" to "UNSIGNED_INTEGER", "onIterationsDone" to "STRING", "audio" to "BOOLEAN", "interpolation" to "STRING",
            "imageCornerRadius" to "FLOAT", "videoCornerRadius" to "FLOAT", "color" to "COLOR", "colorEnd" to "COLOR",
            "gradientType" to "STRING", "pillarboxes" to "BOOLEAN", "pillarboxThreshold" to P, "scanlines" to "BOOLEAN",
            "delay" to "FLOAT", "fadeInType" to "STRING", "fadeInTime" to "FLOAT", "scrollFadeIn" to "BOOLEAN", "brightness" to "FLOAT",
            "opacity" to "FLOAT", "saturation" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "animation" to props(
            "pos" to P, "size" to P, "maxSize" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P,
            "scaleFactor" to "FLOAT", "stationary" to "STRING", "metadataElement" to "BOOLEAN", "path" to "PATH", "speed" to "FLOAT",
            "direction" to "STRING", "iterationCount" to "UNSIGNED_INTEGER", "interpolation" to "STRING", "cornerRadius" to "FLOAT",
            "color" to "COLOR", "colorEnd" to "COLOR", "gradientType" to "STRING", "brightness" to "FLOAT", "opacity" to "FLOAT",
            "saturation" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "badges" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "stationary" to "STRING",
            "horizontalAlignment" to "STRING", "direction" to "STRING", "lines" to "UNSIGNED_INTEGER", "itemsPerLine" to "UNSIGNED_INTEGER",
            "itemMargin" to P, "slots" to "STRING", "controllerPos" to P, "controllerSize" to "FLOAT", "customBadgeIcon" to "PATH",
            "customControllerIcon" to "PATH", "folderLinkPos" to P, "folderLinkSize" to "FLOAT", "customFolderLinkIcon" to "PATH",
            "badgeIconColor" to "COLOR", "badgeIconColorEnd" to "COLOR", "badgeIconGradientType" to "STRING",
            "controllerIconColor" to "COLOR", "controllerIconColorEnd" to "COLOR", "controllerIconGradientType" to "STRING",
            "folderLinkIconColor" to "COLOR", "folderLinkIconColorEnd" to "COLOR", "folderLinkIconGradientType" to "STRING",
            "interpolation" to "STRING", "opacity" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "text" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "stationary" to "STRING",
            "text" to "STRING", "systemdata" to "STRING", "metadata" to "STRING", "defaultValue" to "STRING",
            "systemNameSuffix" to "BOOLEAN", "letterCaseSystemNameSuffix" to "STRING", "metadataElement" to "BOOLEAN",
            "gameselector" to "STRING", "gameselectorEntry" to "UNSIGNED_INTEGER", "container" to "BOOLEAN",
            "containerType" to "STRING", "containerVerticalSnap" to "BOOLEAN", "containerScrollSpeed" to "FLOAT",
            "containerStartDelay" to "FLOAT", "containerResetDelay" to "FLOAT", "containerScrollGap" to "FLOAT",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "horizontalAlignment" to "STRING", "verticalAlignment" to "STRING",
            "color" to "COLOR", "backgroundColor" to "COLOR", "backgroundMargins" to P, "backgroundCornerRadius" to "FLOAT",
            "letterCase" to "STRING", "lineSpacing" to "FLOAT", "opacity" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "datetime" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "stationary" to "STRING",
            "metadata" to "STRING", "defaultValue" to "STRING", "gameselector" to "STRING", "gameselectorEntry" to "UNSIGNED_INTEGER",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "horizontalAlignment" to "STRING", "verticalAlignment" to "STRING",
            "color" to "COLOR", "backgroundColor" to "COLOR", "backgroundMargins" to P, "backgroundCornerRadius" to "FLOAT",
            "letterCase" to "STRING", "lineSpacing" to "FLOAT", "format" to "STRING", "displayRelative" to "BOOLEAN",
            "opacity" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "gamelistinfo" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "stationary" to "STRING",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "horizontalAlignment" to "STRING", "verticalAlignment" to "STRING",
            "color" to "COLOR", "backgroundColor" to "COLOR", "opacity" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "rating" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "stationary" to "STRING",
            "hideIfZero" to "BOOLEAN", "gameselector" to "STRING", "gameselectorEntry" to "UNSIGNED_INTEGER",
            "interpolation" to "STRING", "color" to "COLOR", "filledPath" to "PATH", "unfilledPath" to "PATH", "overlay" to "BOOLEAN",
            "opacity" to "FLOAT", "visible" to "BOOLEAN", "zIndex" to "FLOAT",
        ),
        "gameselector" to props("selection" to "STRING", "gameCount" to "UNSIGNED_INTEGER", "allowDuplicates" to "BOOLEAN"),
        "helpsystem" to props(
            "pos" to P, "posDimmed" to P, "origin" to P, "originDimmed" to P, "rotation" to "FLOAT", "rotationOrigin" to P,
            "textColor" to "COLOR", "textColorDimmed" to "COLOR", "iconColor" to "COLOR", "iconColorDimmed" to "COLOR",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "fontSizeDimmed" to "FLOAT", "scope" to "STRING", "entries" to "STRING",
            "entryLayout" to "STRING", "entryRelativeScale" to "FLOAT", "entrySpacing" to "FLOAT", "entrySpacingDimmed" to "FLOAT",
            "iconTextSpacing" to "FLOAT", "iconTextSpacingDimmed" to "FLOAT", "letterCase" to "STRING", "backgroundColor" to "COLOR",
            "backgroundColorEnd" to "COLOR", "backgroundGradientType" to "STRING", "backgroundHorizontalPadding" to P,
            "backgroundVerticalPadding" to P, "backgroundCornerRadius" to "FLOAT", "opacity" to "FLOAT", "opacityDimmed" to "FLOAT",
            "customButtonIcon" to "PATH",
        ),
        "systemstatus" to props(
            "pos" to P, "height" to "FLOAT", "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "scope" to "STRING",
            "fontPath" to "PATH", "textRelativeScale" to "FLOAT", "color" to "COLOR", "backgroundColor" to "COLOR",
            "backgroundColorEnd" to "COLOR", "backgroundGradientType" to "STRING", "backgroundHorizontalPadding" to P,
            "backgroundVerticalPadding" to P, "backgroundCornerRadius" to "FLOAT", "entries" to "STRING", "entrySpacing" to "FLOAT",
            "customIcon" to "PATH", "opacity" to "FLOAT",
        ),
        "clock" to props(
            "pos" to P, "size" to P, "origin" to P, "rotation" to "FLOAT", "rotationOrigin" to P, "scope" to "STRING",
            "fontPath" to "PATH", "fontSize" to "FLOAT", "horizontalAlignment" to "STRING", "verticalAlignment" to "STRING",
            "color" to "COLOR", "backgroundColor" to "COLOR", "backgroundColorEnd" to "COLOR", "backgroundGradientType" to "STRING",
            "backgroundHorizontalPadding" to P, "backgroundVerticalPadding" to P, "backgroundCornerRadius" to "FLOAT",
            "format" to "STRING", "opacity" to "FLOAT",
        ),
        "sound" to props("path" to "PATH"),
    )

    private fun props(vararg entries: Pair<String, String>): Map<String, PropertyType> =
        entries.associate { (name, type) -> name to PropertyType.valueOf(type) }
}
