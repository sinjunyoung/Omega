package com.sinjunyoung.omega.ui.esde

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key as composeKey
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.scraper.ScraperState
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.CarouselType
import com.sinjunyoung.omega.esde.DateText
import com.sinjunyoung.omega.esde.Flexbox
import com.sinjunyoung.omega.esde.GamelistText
import com.sinjunyoung.omega.esde.GridLayout
import com.sinjunyoung.omega.esde.HAlign
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.HelpPrompt
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.SystemKind
import com.sinjunyoung.omega.esde.MetadataLabels
import com.sinjunyoung.omega.esde.ScrollRepeater
import com.sinjunyoung.omega.esde.TextScroll
import com.sinjunyoung.omega.esde.TransitionAnimation
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.applyLetterCase
import com.sinjunyoung.omega.library.RomEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// What the gamelist view draws for a game, built off the main thread: its texts, images, badges and video

class BadgeImage(val position: Vec2, val size: Vec2, val bitmap: androidx.compose.ui.graphics.ImageBitmap)

/** What the gamelist shows for the selected game, by slot index. */
internal class GameView(
    val key: String,
    val texts: Map<Int, TextNode>,
    val images: Map<Int, ImageNode>,
    val badges: Map<Int, List<BadgeImage>>,
    /** The game's own video (a video folder beside it), else null: its video elements then play the theme's default. */
    val video: String?,
)

internal fun itemImage(primary: GamelistPrimary, entry: RomEntry, gameData: EsdeGameData, assets: EsdeAssets, screen: EsdeScreen): CarouselImage? = when (primary) {
    is GamelistPrimary.Grid -> {
        val config = primary.config
        val path = gameData.media(config.imageTypes.ifEmpty { listOf("marquee") }, entry) ?: config.defaultImage?.takeIf { java.io.File(it).isFile }
        path?.let { EsdeImages.fitted(it, config.imageSize, config.imageFit, config.imageCropPos, screen, assets) }
    }
    is GamelistPrimary.Carousel -> {
        val config = primary.config
        val path = gameData.media(primary.imageTypes, entry) ?: primary.defaultImage
        path?.let { EsdeImages.fitted(it, config.scaledItemSize, config.imageFit, config.imageCropPos, screen, assets) }
    }
    is GamelistPrimary.TextList -> null
}

internal fun buildGameView(
    data: GamelistViewData,
    entry: RomEntry,
    favorite: Boolean,
    gameData: EsdeGameData,
    assets: EsdeAssets,
    screen: EsdeScreen,
    labels: MetadataLabels,
): GameView {
    val meta = gameData.meta(data.system, entry, favorite)
    val texts = HashMap<Int, TextNode>()
    val images = HashMap<Int, ImageNode>()
    val badges = HashMap<Int, List<BadgeImage>>()
    for ((index, slot) in data.slots.withIndex()) {
        when (slot) {
            is GamelistSlot.MetaText -> {
                var value = GamelistText.value(slot.metadata, meta, labels, slot.defaultValue) ?: continue
                if (slot.metadata == "name" && slot.systemNameSuffix && data.system.isCollection) {
                    value = GamelistText.withSystemSuffix(value, gameData.shortName(entry), slot.suffixCase)
                }
                texts[index] = slot.template.withText(value)
            }
            is GamelistSlot.Date -> {
                val value = when (slot.metadata) {
                    "releasedate" -> meta.year?.let { DateText.format(slot.format, it, meta.month, meta.day) }
                    else -> DateText.lastPlayed(meta.lastPlayed, slot.relative, slot.format, labels, slot.defaultValue)
                } ?: slot.defaultValue ?: continue
                texts[index] = slot.template.withText(value)
            }
            is GamelistSlot.GameImage -> gameImage(slot, entry, gameData, assets, screen)?.let { images[index] = it }
            is GamelistSlot.Video -> slot.image?.let { gameImage(it, entry, gameData, assets, screen) }?.let { images[index] = it }
            is GamelistSlot.Badges -> {
                val spec = slot.spec
                val visible = spec.slots.filter { badge ->
                    when (badge) {
                        "favorite" -> favorite
                        "altemulator" -> meta.altEmulator != null
                        else -> false
                    } && spec.icons[badge] != null
                }
                val sizes = visible.map { assets.sourceSize(spec.icons.getValue(it)) ?: Vec2(1f, 1f) }
                val items = Flexbox.layout(spec.flexbox, spec.slots.size, sizes, screen.width, screen.height)
                badges[index] = items.mapIndexedNotNull { i, item ->
                    assets.bitmap(spec.icons.getValue(visible[i]), item.size.x, item.size.y)?.let { BadgeImage(item.position, item.size, it) }
                }
            }
            else -> Unit
        }
    }
    val video = if (data.slots.any { it is GamelistSlot.Video && !it.static }) gameData.video(entry)?.path else null
    return GameView(entry.key, texts, images, badges, video)
}

internal fun gameImage(slot: GamelistSlot.GameImage, entry: RomEntry, gameData: EsdeGameData, assets: EsdeAssets, screen: EsdeScreen): ImageNode? {
    val path = gameData.media(slot.imageTypes, entry) ?: slot.element.path("default")?.takeIf { java.io.File(it).isFile } ?: return null
    return EsdeNodeFactory.image(slot.element, screen, assets, slot.zIndex, path)
}

internal fun DrawScope.drawBadges(spec: BadgeSpec, items: List<BadgeImage>, opacity: Float) {
    if (items.isEmpty()) {
        return
    }
    val base = EsdeTransforms.component(Affine.Identity, spec.pos, spec.flexbox.size, spec.origin, 1f, spec.rotation, spec.rotationOrigin)
    for (item in items) {
        esdeImage(
            base.translate(item.position.x, item.position.y),
            item.bitmap,
            ImageFrame(item.size),
            ImagePaint(spec.color, spec.colorEnd, spec.gradientHorizontal, opacity = spec.opacity * opacity, linear = spec.linear),
        )
    }
}
