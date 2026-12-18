package com.sinjunyoung.omega.ui.esde

import com.sinjunyoung.omega.esde.BadgeSlots
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.Flexbox
import com.sinjunyoung.omega.esde.FlexboxConfig
import com.sinjunyoung.omega.esde.GamelistText
import com.sinjunyoung.omega.esde.GridConfig
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.TextListConfig
import com.sinjunyoung.omega.esde.ThemeData
import com.sinjunyoung.omega.esde.ThemeElement
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.VideoSpec
import com.sinjunyoung.omega.esde.ViewOverlays
import java.io.File

sealed class GamelistPrimary {
    abstract val zIndex: Float
    abstract val fadeAbovePrimary: Boolean
    abstract val letterCase: LetterCase
    abstract val letterCaseAutoCollections: LetterCase
    abstract val letterCaseCustomCollections: LetterCase
    abstract val systemNameSuffix: Boolean
    abstract val letterCaseSystemNameSuffix: LetterCase

    class TextList(val config: TextListConfig) : GamelistPrimary() {
        override val zIndex get() = config.zIndex
        override val fadeAbovePrimary get() = config.fadeAbovePrimary
        override val letterCase get() = config.letterCase
        override val letterCaseAutoCollections get() = config.letterCaseAutoCollections
        override val letterCaseCustomCollections get() = config.letterCaseCustomCollections
        override val systemNameSuffix get() = config.systemNameSuffix
        override val letterCaseSystemNameSuffix get() = config.letterCaseSystemNameSuffix
    }

    class Grid(val config: GridConfig) : GamelistPrimary() {
        override val zIndex get() = config.zIndex
        override val fadeAbovePrimary get() = config.fadeAbovePrimary
        override val letterCase get() = config.letterCase
        override val letterCaseAutoCollections get() = config.letterCaseAutoCollections
        override val letterCaseCustomCollections get() = config.letterCaseCustomCollections
        override val systemNameSuffix get() = config.systemNameSuffix
        override val letterCaseSystemNameSuffix get() = config.letterCaseSystemNameSuffix
    }

    class Carousel(val config: CarouselConfig, val imageTypes: List<String>, val defaultImage: String?, override val systemNameSuffix: Boolean, override val letterCaseSystemNameSuffix: LetterCase) : GamelistPrimary() {
        override val zIndex get() = config.zIndex
        override val fadeAbovePrimary get() = config.fadeAbovePrimary
        override val letterCase get() = config.letterCase
        override val letterCaseAutoCollections get() = config.letterCaseAutoCollections
        override val letterCaseCustomCollections get() = config.letterCaseCustomCollections
    }
}

class BadgeSpec(
    val pos: Vec2,
    val origin: Vec2,
    val rotation: Float,
    val rotationOrigin: Vec2,
    val flexbox: FlexboxConfig,
    val slots: List<String>,
    val icons: Map<String, String>,
    val color: Long,
    val colorEnd: Long,
    val gradientHorizontal: Boolean,
    val linear: Boolean,
    val opacity: Float,
)

sealed class GamelistSlot {
    abstract val zIndex: Float

    /** Hidden while scrolling fast, like ES-DE's scrollHide components. */
    abstract val scrollHide: Boolean

    /** The element's `stationary`: held on the screen during view slides (GamelistView::render). */
    open val stationary: Stationary get() = Stationary.NEVER

    /** The element's `renderDuringTransitions` (images only; true for every other element, as in ES-DE). */
    open val renderDuringTransitions: Boolean get() = true

    class Static(val node: EsdeNode, override val scrollHide: Boolean) : GamelistSlot() {
        override val zIndex get() = node.zIndex
        override val stationary get() = node.stationary
        override val renderDuringTransitions get() = node.renderDuringTransitions
    }

    class GameImage(val element: ThemeElement, override val zIndex: Float, val imageTypes: List<String>) : GamelistSlot() {
        override val scrollHide get() = true
        override val stationary = stationaryOf(element.string("stationary"))
        override val renderDuringTransitions = element.bool("renderDuringTransitions") ?: true
    }

    /**
     * A `<video>`: a static one ([VideoSpec.staticPath], playing for as long as the view is shown) or the game's video, which
     * for Omega is the theme's default video, restarted for each game, with [image] (the game's imageType media) shown when
     * there's no video and during the start delay.
     */
    class Video(val spec: VideoSpec, val image: GameImage?) : GamelistSlot() {
        val static: Boolean get() = spec.staticPath != null
        override val zIndex get() = spec.zIndex
        override val scrollHide get() = if (static) spec.metadataElement else spec.imageTypes.isNotEmpty()
        override val stationary = stationaryOf(spec.stationary)
    }

    class MetaText(
        val template: TextNode,
        val metadata: String,
        val defaultValue: String?,
        val systemNameSuffix: Boolean,
        val suffixCase: LetterCase,
        override val scrollHide: Boolean,
    ) : GamelistSlot() {
        override val zIndex get() = template.zIndex
        override val stationary get() = template.stationary
    }

    /** [relative]: displayRelative, on by default for lastplayed ("3 days ago"). */
    class Date(val template: TextNode, val metadata: String, val format: String, val defaultValue: String?, val relative: Boolean) : GamelistSlot() {
        override val zIndex get() = template.zIndex
        override val scrollHide get() = true
        override val stationary get() = template.stationary
    }

    class Badges(val spec: BadgeSpec, override val zIndex: Float, override val stationary: Stationary) : GamelistSlot() {
        override val scrollHide get() = true
    }

    class Info(val template: TextNode) : GamelistSlot() {
        override val zIndex get() = template.zIndex
        override val scrollHide get() = false
        override val stationary get() = template.stationary
    }

    class Primary(override val zIndex: Float) : GamelistSlot() {
        override val scrollHide get() = false
    }
}

class GamelistViewData(
    val system: EsdeSystem,
    val primary: GamelistPrimary,
    val slots: List<GamelistSlot>,
    /** The view's helpsystem, clock and systemstatus elements. */
    val overlays: ViewOverlays? = null,
)

object GamelistViewLoader {
    private val imageElementTypes = setOf("image", "miximage", "marquee", "screenshot", "titlescreen", "cover", "backcover", "3dbox", "physicalmedia", "fanart")

    fun load(system: EsdeSystem, theme: ThemeData, screen: EsdeScreen, assets: EsdeAssets, builtins: File): GamelistViewData {
        val elements = theme.elements("gamelist")
        val slots = ArrayList<GamelistSlot>()
        var primary: GamelistPrimary? = null
        for (element in elements.values) {
            if (element.bool("visible") == false && element.type !in setOf("carousel", "grid", "textlist")) {
                continue
            }
            when (element.type) {
                "carousel", "grid", "textlist" -> {
                    if (primary != null) {
                        continue
                    }
                    val created = primaryOf(element, screen)
                    primary = created
                    slots += GamelistSlot.Primary(created.zIndex)
                }
                "image" -> {
                    val imageTypes = imageTypes(element.string("imageType"))
                    val metadataElement = element.bool("metadataElement") == true
                    if (imageTypes.isNotEmpty()) {
                        slots += GamelistSlot.GameImage(element, element.float("zIndex") ?: 30f, imageTypes)
                    } else if (!element.has("gameselector")) {
                        EsdeNodeFactory.image(element, screen, assets, 30f)?.let { slots += GamelistSlot.Static(it, metadataElement) }
                    }
                }
                "video" -> {
                    val spec = VideoSpec.from(element, screen.width, screen.height)
                    if (element.has("path")) {
                        // GamelistView's static videos; a missing file leaves the element empty.
                        if (spec.staticPath != null) {
                            slots += GamelistSlot.Video(spec, null)
                        }
                    } else if (!element.has("gameselector")) {
                        // Omega has no game videos yet, so this is what ES-DE shows for a game without one: the default
                        // video if the theme has one, and the image.
                        val imageTypes = imageTypes(element.string("imageType"))
                        val image = if (imageTypes.isNotEmpty()) GamelistSlot.GameImage(videoImage(element), spec.zIndex, imageTypes) else null
                        if (image != null || spec.defaultPath != null) {
                            slots += GamelistSlot.Video(spec, image)
                        }
                    }
                }
                // Faded out while scrolling fast only when it's a metadataElement.
                "animation" -> AnimationNode.create(element, screen, decode = true)?.let { slots += GamelistSlot.Static(it, it.spec.metadataElement) }
                "text" -> {
                    if (element.has("gameselector")) {
                        continue
                    }
                    val metadata = element.string("metadata")?.takeIf { it in GamelistText.textMetadata && !element.has("systemdata") }
                    val metadataElement = element.bool("metadataElement") == true
                    val template = EsdeNodeFactory.text(element, screen, assets, 40f, if (metadata != null) "" else null) ?: continue
                    if (metadata == null) {
                        slots += GamelistSlot.Static(template, metadataElement)
                    } else {
                        slots += GamelistSlot.MetaText(
                            template = template,
                            metadata = metadata,
                            defaultValue = defaultValue(element),
                            systemNameSuffix = (metadata == "name" || metadata == "description") && element.bool("systemNameSuffix") != false,
                            suffixCase = when (element.string("letterCaseSystemNameSuffix")) {
                                "lowercase" -> LetterCase.LOWERCASE
                                "capitalize" -> LetterCase.CAPITALIZE
                                else -> LetterCase.UPPERCASE
                            },
                            scrollHide = metadataElement || metadata !in GamelistText.systemMetadata,
                        )
                    }
                }
                "datetime" -> {
                    if (element.has("gameselector")) {
                        continue
                    }
                    val metadata = element.string("metadata")?.takeIf { it == "releasedate" || it == "lastplayed" } ?: continue
                    val template = EsdeNodeFactory.text(element, screen, assets, 40f, "") ?: continue
                    slots += GamelistSlot.Date(template, metadata, element.string("format") ?: "%Y-%m-%d", defaultValue(element), element.bool("displayRelative") ?: (metadata == "lastplayed"))
                }
                "gamelistinfo" -> EsdeNodeFactory.text(element, screen, assets, 45f, "")?.let { slots += GamelistSlot.Info(it) }
                "badges" -> badges(element, screen, builtins)?.let { slots += GamelistSlot.Badges(it, element.float("zIndex") ?: 35f, stationaryOf(element.string("stationary"))) }
            }
        }
        val resolved = primary ?: GamelistPrimary.TextList(TextListConfig.from(null, screen.width, screen.height)).also {
            slots += GamelistSlot.Primary(it.zIndex)
        }
        val sorted = slots.withIndex().sortedWith(compareBy({ it.value.zIndex }, { it.index })).map { it.value }
        return GamelistViewData(system, resolved, sorted, ViewOverlays.from(theme, "gamelist", screen.width, screen.height))
    }

    private fun primaryOf(element: ThemeElement, screen: EsdeScreen): GamelistPrimary = when (element.type) {
        "grid" -> GamelistPrimary.Grid(GridConfig.from(element, screen.width, screen.height))
        "carousel" -> GamelistPrimary.Carousel(
            config = CarouselConfig.from(element, screen.width, screen.height),
            imageTypes = GridConfig.imageTypes(element.string("imageType")).ifEmpty { listOf("marquee") },
            defaultImage = element.path("defaultImage")?.takeIf { File(it).isFile },
            systemNameSuffix = element.bool("systemNameSuffix") ?: true,
            letterCaseSystemNameSuffix = when (element.string("letterCaseSystemNameSuffix")) {
                "lowercase" -> LetterCase.LOWERCASE
                "capitalize" -> LetterCase.CAPITALIZE
                else -> LetterCase.UPPERCASE
            },
        )
        else -> GamelistPrimary.TextList(TextListConfig.from(element, screen.width, screen.height))
    }

    /** The image part of a video element, as an image element: sized by the image properties, else by the video's. */
    fun videoImage(video: ThemeElement): ThemeElement {
        val image = ThemeElement("image")
        for (name in listOf("pos", "origin", "rotation", "rotationOrigin", "stationary", "interpolation", "color", "colorEnd", "gradientType", "brightness", "opacity", "saturation", "visible", "zIndex")) {
            video.properties[name]?.let { image.properties[name] = it }
        }
        when {
            video.has("imageSize") -> image.properties["size"] = video.properties.getValue("imageSize")
            video.has("imageMaxSize") -> image.properties["maxSize"] = video.properties.getValue("imageMaxSize")
            video.has("imageCropSize") -> {
                image.properties["cropSize"] = video.properties.getValue("imageCropSize")
                video.properties["imageCropPos"]?.let { image.properties["cropPos"] = it }
            }
            video.has("size") -> image.properties["size"] = video.properties.getValue("size")
            video.has("maxSize") -> image.properties["maxSize"] = video.properties.getValue("maxSize")
            video.has("cropSize") -> {
                image.properties["cropSize"] = video.properties.getValue("cropSize")
                video.properties["cropPos"]?.let { image.properties["cropPos"] = it }
            }
        }
        video.properties["imageCornerRadius"]?.let { image.properties["cornerRadius"] = it }
        video.properties["defaultImage"]?.let { image.properties["default"] = it }
        return image
    }

    private fun defaultValue(element: ThemeElement): String? = element.string("defaultValue")?.let { if (it == ":space:") " " else it }

    fun imageTypes(value: String?): List<String> {
        value ?: return emptyList()
        val types = value.split(' ', '\t', '\r', '\n', ',').filter { it.isNotEmpty() }
        return if (types.all { it in imageElementTypes }) types else emptyList()
    }

    private fun badges(element: ThemeElement, screen: EsdeScreen, builtins: File): BadgeSpec? {
        val slots = BadgeSlots.parse(element.string("slots")).ifEmpty { return null }
        val icons = HashMap<String, String>()
        for (slot in slots) {
            val custom = element.path("badge_$slot")?.takeIf { File(it).isFile }
            val builtin = File(builtins, "badge_$slot.svg").takeIf { it.isFile }?.path
            (custom ?: builtin)?.let { icons[slot] = it }
        }
        val rotation = element.float("rotation") ?: 0f
        val color = element.color("badgeIconColor") ?: 0xFFFFFFFF
        return BadgeSpec(
            pos = element.pair("pos")?.let(screen::denormalize) ?: Vec2.Zero,
            origin = element.pair("origin")?.clamp(0f, 1f) ?: Vec2.Zero,
            rotation = rotation,
            rotationOrigin = element.pair("rotationOrigin")?.clamp(0f, 1f) ?: Vec2(0.5f, 0.5f),
            flexbox = FlexboxConfig(
                size = (element.pair("size")?.let(screen::denormalize) ?: Vec2.Zero).let {
                    Vec2(it.x.coerceIn(screen.width * 0.03f, screen.width), it.y.coerceIn(screen.height * 0.03f, screen.height))
                },
                rowDirection = element.string("direction") != "column",
                alignment = when (element.string("horizontalAlignment")) {
                    "center" -> HAlign.CENTER
                    "right" -> HAlign.RIGHT
                    else -> HAlign.LEFT
                },
                lines = element.uint("lines")?.toInt()?.takeIf { it in 1..10 } ?: 3,
                itemsPerLine = element.uint("itemsPerLine")?.toInt()?.takeIf { it in 1..10 } ?: 4,
                itemMargin = Flexbox.margin(
                    element.pair("itemMargin")?.takeIf { (it.x == -1f || it.y == -1f) || (it.x in 0f..0.2f && it.y in 0f..0.2f) }
                        ?: Vec2(0.01f, 0.01f),
                    screen.width,
                    screen.height,
                ),
            ),
            slots = slots,
            icons = icons,
            color = color,
            colorEnd = element.color("badgeIconColorEnd") ?: color,
            gradientHorizontal = element.string("badgeIconGradientType") != "vertical",
            linear = when (element.string("interpolation")) {
                "linear" -> true
                "nearest" -> false
                else -> rotation != 0f && rotation % 90f != 0f
            },
            opacity = element.float("opacity")?.coerceIn(0f, 1f) ?: 1f,
        )
    }
}
