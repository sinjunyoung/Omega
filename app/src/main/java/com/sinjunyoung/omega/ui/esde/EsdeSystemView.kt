package com.sinjunyoung.omega.ui.esde

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.key as composeKey
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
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
import androidx.compose.ui.text.rememberTextMeasurer
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.CarouselType
import com.sinjunyoung.omega.esde.HelpPrompt
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.SystemKind
import com.sinjunyoung.omega.esde.applyLetterCase
import com.sinjunyoung.omega.home.PlayStat
import com.sinjunyoung.omega.library.RomEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private class PageText(val node: TextNode, val box: TextBox)

@Composable
fun EsdeSystemView(
    data: SystemViewData,
    screen: EsdeScreen,
    assets: EsdeAssets,
    gameData: EsdeGameData,
    favorites: Set<String>,
    /** The play database, for the gameselectors' lastplayed and mostplayed. */
    plays: Map<String, PlayStat>,
    initialCursor: Int,
    onCursor: (Int) -> Unit,
    onOpen: (SystemPage) -> Unit,
    onSystemMenu: (SystemPage) -> Unit,
    onMenu: () -> Unit,
    /** ES-DE's own icons (help, system status). */
    builtins: java.io.File? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val labels = remember(context) { esdeLabels(context) }
    val config = data.carousel
    val pages = data.pages
    val currentOnCursor by rememberUpdatedState(onCursor)
    val motion = remember(data) {
        CarouselMotion(
            scope, pages.size, config.instantItemTransitions, data.transition, config.fastScrolling,
            onCursor = { currentOnCursor(it) },
            onScroll = { NavigationSounds.play(NavSound.SYSTEMBROWSE) },
        ).also { motion ->
            if (initialCursor in pages.indices && initialCursor != 0) {
                motion.drag(initialCursor.toFloat(), sound = false)
            }
        }
    }
    val pageTexts = remember(data, measurer) {
        pages.map { page ->
            page.nodes.filterIsInstance<TextNode>().associateWith { node ->
                EsdeTextLayout.measure(measurer, density, node.displayText(), node.font, node.fontSize, node.lineSpacing, node.horizontalAlignment, node.sizeSpec)
            }
        }
    }
    val visuals = remember(data, measurer) {
        val font = assets.font(config.fontPath)
        pages.map { page ->
            if (page.carouselImage != null) {
                CarouselVisual(page.carouselImage, null)
            } else {
                val text = applyLetterCase(page.carouselText, if (config.letterCase == LetterCase.UNDEFINED) LetterCase.NONE else config.letterCase)
                CarouselVisual(null, EsdeTextLayout.measure(measurer, density, text, font, config.fontSize, config.lineSpacing, config.itemHorizontalAlignment, config.scaledItemSize, config.textRelativeScale))
            }
        }
    }

    val overlayHits = remember { OverlayHits() }
    val currentOnOpen by rememberUpdatedState(onOpen)
    val currentOnSystemMenu by rememberUpdatedState(onSystemMenu)
    val currentOnMenu by rememberUpdatedState(onMenu)
    val chooseLabel = stringResource(R.string.esde_help_choose)
    val selectLabel = stringResource(R.string.esde_help_select)
    val optionsLabel = stringResource(R.string.esde_help_options)
    val menuLabel = stringResource(R.string.esde_help_menu)

    // The stage's view slide, for the elements held on the screen (betweenViews) or hidden (renderDuringTransitions).
    val placement = LocalStagePlacement.current

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        withFrameNanos { }
        EsdeStartup.mark("system view drawn")
    }
    val refocus = LocalEsdeRefocus.current
    LaunchedEffect(refocus) {
        if (refocus != 0) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val horizontal = config.type == CarouselType.HORIZONTAL || config.type == CarouselType.HORIZONTAL_WHEEL
    val dragUnit = when (config.type) {
        CarouselType.HORIZONTAL -> (config.size.x - config.itemSize.x * config.maxItemCount) / config.maxItemCount + config.itemSize.x
        CarouselType.VERTICAL -> (config.size.y - config.itemSize.y * config.maxItemCount) / config.maxItemCount + config.itemSize.y
        else -> config.itemSize.y
    }.let { if (abs(it) < 1f) 1f else it }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .onKeyEvent { event ->
                val back = if (horizontal) Key.DirectionLeft else Key.DirectionUp
                val forward = if (horizontal) Key.DirectionRight else Key.DirectionDown
                when (event.type) {
                    KeyEventType.KeyDown -> when (event.key) {
                        back, forward -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                motion.press(if (event.key == back) -1 else 1)
                            }
                            true
                        }
                        Key.ButtonA, Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                pages.getOrNull(motion.cursor)?.let(onOpen)
                            }
                            true
                        }
                        Key.ButtonStart, Key.Menu -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                onMenu()
                            }
                            true
                        }
                        Key.ButtonSelect -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                pages.getOrNull(motion.cursor)?.let(onSystemMenu)
                            }
                            true
                        }
                        else -> false
                    }
                    KeyEventType.KeyUp -> when (event.key) {
                        back, forward -> {
                            motion.release()
                            true
                        }
                        Key.ButtonA, Key.Enter, Key.DirectionCenter, Key.NumPadEnter, Key.ButtonStart, Key.Menu, Key.ButtonSelect -> true
                        else -> false
                    }
                    else -> false
                }
            }
            .focusable()
            .pointerInput(data) {
                detectTapGestures(
                    onTap = { offset ->
                        // A help entry does what its button does.
                        if (overlayHits.tap(offset)) {
                            return@detectTapGestures
                        }
                        val items = CarouselLayout.items(config, motion.entryCam, pages.size, motion.positiveDirection)
                        val hit = CarouselRenderer.hitTest(config, visuals, items, offset.x, offset.y) ?: return@detectTapGestures
                        if (hit == motion.cursor && !motion.animating) {
                            pages.getOrNull(hit)?.let(onOpen)
                        } else {
                            motion.jumpTo(hit)
                        }
                    },
                    onLongPress = { offset ->
                        val items = CarouselLayout.items(config, motion.entryCam, pages.size, motion.positiveDirection)
                        val hit = CarouselRenderer.hitTest(config, visuals, items, offset.x, offset.y)
                        if (hit != null) {
                            motion.jumpTo(hit)
                            pages.getOrNull(hit)?.let(onSystemMenu)
                        } else {
                            onMenu()
                        }
                    },
                )
            }
            .pointerInput(data) {
                var start = 0f
                var travelled = 0f
                val tracker = VelocityTracker()
                detectDragGestures(
                    onDragStart = {
                        start = motion.entryCam
                        travelled = 0f
                        tracker.resetTracking()
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity()
                        val speed = (if (horizontal) velocity.x else velocity.y) / dragUnit
                        val cam = start - travelled / dragUnit
                        val target = when {
                            speed > 2f -> floor(cam).toInt()
                            speed < -2f -> ceil(cam).toInt()
                            else -> cam.roundToInt()
                        }
                        motion.settle(target)
                    },
                    onDragCancel = { motion.settle(motion.cursor) },
                    onDrag = { change, amount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        travelled += if (horizontal) amount.x else amount.y
                        motion.drag(start - travelled / dragUnit)
                    },
                )
            },
    ) {
        // The selected system's videos (ES-DE stops the others); each sits between two Canvas layers at its place in the
        // drawing order, so what the theme puts above a video stays above it.
        val cursor = motion.cursor

        // Gameselectors: selecting a system refreshes its selectors (random ones pick again; the others follow the plays)
        // and sets the elements showing their games. The pages left keep what they showed.
        val selections = remember(data) { HashMap<Int, Map<String, List<RomEntry>>>() }
        val contents = remember(data) { mutableStateMapOf<Int, SelectorContent>() }
        LaunchedEffect(data, cursor, plays, favorites) {
            val page = pages.getOrNull(cursor) ?: return@LaunchedEffect
            if (page.selectors.isEmpty()) {
                return@LaunchedEffect
            }
            val selected = SelectorContents.select(page, selections[cursor].orEmpty(), plays)
            selections[cursor] = selected
            contents[cursor] = withContext(Dispatchers.IO) { SelectorContents.build(page, selected, favorites, gameData, assets, screen, labels) }
        }
        val shownContents = contents.toMap()
        val contentBoxes = remember(shownContents, measurer) {
            shownContents.mapValues { (_, content) ->
                content.nodes.values.filterIsInstance<TextNode>().associateWith { node ->
                    EsdeTextLayout.measure(measurer, density, node.displayText(), node.font, node.fontSize, node.lineSpacing, node.horizontalAlignment, node.sizeSpec)
                }
            }
        }

        // Static videos, and videos whose gameselector found a game (its own video, else the default one).
        val content = shownContents[cursor]
        val videos = remember(data, cursor, content) {
            pages.getOrNull(cursor)?.nodes?.filterIsInstance<VideoNode>().orEmpty()
                .filter { it.spec.staticPath != null || content?.videoGames?.contains(it) == true }
        }
        val players = remember(videos) {
            videos.map { EsdeVideoPlayer(context, it.spec.staticPath ?: content?.videoPaths?.get(it) ?: it.spec.defaultPath!!, it.spec, scope) }
        }
        players.forEach { player -> composeKey(player) { VideoLifecycle(player) } }
        val playersByNode = remember(players) { videos.zip(players).toMap() }
        val selectorDraw = SelectorDraw(shownContents, contentBoxes, videos.toSet()) { node ->
            // VideoComponent::renderStaticImage: shown without a video, during the delay, and after the last pass if set so.
            val player = playersByNode[node]
            when {
                player == null -> true
                player.done -> node.spec.imageWhenDone
                !player.started -> node.spec.showsImageDuringDelay
                else -> false
            }
        }
        // The selected system's animations play from the start (onCursorChanged's resetComponent); the system left keeps
        // the frame it was at (onTransition's setPauseAnimation).
        val animations = remember(data, cursor) { pages.getOrNull(cursor)?.nodes?.filterIsInstance<AnimationNode>().orEmpty() }
        AnimationTicker(animations)
        AnimationRelease(data) { pages.flatMap { it.nodes.filterIsInstance<AnimationNode>() } }
        // SystemView::update doesn't update the videos while the carousel scrolls with a held key.
        val scrolling = motion.scrolling
        LaunchedEffect(players, scrolling) {
            if (!scrolling) {
                players.forEachIndexed { index, player ->
                    // startVideoPlayer waits out the delay only when there's an image to show meanwhile (or imageType none).
                    val hasImage = content?.nodes?.containsKey(videos[index]) == true
                    player.start(if (hasImage || player.spec.imageTypeNone) player.spec.startDelay else 0)
                }
            }
        }
        for (segment in 0..videos.size) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val viewCam = motion.viewCam
                val entryCam = motion.entryCam
                val animating = motion.animating
                val fade = motion.fade
                val layers = DrawLayers(segment, cursorSlot(viewCam, pages.size, motion.cursor, animating))
                val items = CarouselLayout.items(config, entryCam, pages.size, motion.positiveDirection)
                drawPages(pages, pageTexts, config, screen, viewCam, motion.cursor, animating, fade, horizontal, above = false, layers, selectorDraw, placement)
                if (layers.drawing) {
                    clipRect(0f, 0f, size.width, size.height) {
                        with(CarouselRenderer) { drawCarousel(config, visuals, items, motion.cursor, Affine.Identity) }
                    }
                }
                drawPages(pages, pageTexts, config, screen, viewCam, motion.cursor, animating, fade, horizontal, above = true, layers, selectorDraw, placement)
            }
            if (segment < videos.size) {
                val node = videos[segment]
                composeKey(players[segment]) {
                    EsdeVideoLayer(players[segment]) { videoPlacement(node, config, screen, pages.size, motion, horizontal, placement) }
                }
            }
        }

        // SystemView::getHelpPrompts (the carousel's direction, select) and ViewController's start menu; Omega's system
        // menu on the back (select) button too, for the systems that have one.
        val page = pages.getOrNull(cursor)
        val prompts = remember(page, horizontal, chooseLabel) {
            if (page == null) {
                emptyList()
            } else {
                buildList {
                    add(HelpAction(HelpPrompt(if (horizontal) "left/right" else "up/down", chooseLabel), null))
                    add(HelpAction(HelpPrompt("a", selectLabel)) { currentOnOpen(page) })
                    if (page.system.kind != SystemKind.AUTO_COLLECTION) {
                        add(HelpAction(HelpPrompt("back", optionsLabel)) { currentOnSystemMenu(page) })
                    }
                    add(HelpAction(HelpPrompt("start", menuLabel)) { currentOnMenu() })
                }
            }
        }
        EsdeOverlayLayer(page?.overlays, prompts, screen, assets, builtins, overlayHits)
    }
}

/** What the gameselectors gave each page, and the selected system's playing videos. */
private class SelectorDraw(
    val contents: Map<Int, SelectorContent>,
    val boxes: Map<Int, Map<TextNode, TextBox>>,
    val playing: Set<VideoNode>,
    val videoImageShown: (VideoNode) -> Boolean,
)

/** Which Canvas layer is drawing: the drawing order is split at each video of the selected system. */
private class DrawLayers(val target: Int, val cursorSlot: Int?) {
    var current = 0
        private set

    val drawing: Boolean get() = current == target

    fun passVideo() {
        current++
    }
}

/** The page position (as in renderElements' loop) the selected system is drawn at; the nearest one if it's drawn twice. */
private fun cursorSlot(viewCam: Float, count: Int, cursor: Int, animating: Boolean): Int? {
    if (count == 0) {
        return null
    }
    var before = viewCam.toInt()
    var after = viewCam.toInt()
    if (animating) {
        before -= 1
        after += 1
    }
    return (before..after).filter { Math.floorMod(it, count) == cursor }.minByOrNull { abs(it - viewCam) }
}

private fun videoPlacement(
    node: VideoNode,
    config: CarouselConfig,
    screen: EsdeScreen,
    count: Int,
    motion: CarouselMotion,
    horizontal: Boolean,
    placement: StagePlacement?,
): VideoPlacement? {
    val viewCam = motion.viewCam
    val animating = motion.animating
    val slot = cursorSlot(viewCam, count, motion.cursor, animating) ?: return null
    val fade = motion.fade
    val above = node.zIndex > config.zIndex
    val offset = slot - viewCam
    var transform = Affine.Identity.translate(
        if (horizontal) Affine.round(offset * screen.width) else 0f,
        if (horizontal) 0f else Affine.round(offset * screen.height),
    )
    var visible = true
    if (animating && (node.stationary == Stationary.ALWAYS || node.stationary == Stationary.WITHIN_VIEW)) {
        visible = motion.cursor == Math.floorMod(viewCam.roundToInt(), count)
        transform = Affine.Identity
    } else if (!animating && placement.holds(node.stationary)) {
        transform = placement!!.onScreen
    }
    return VideoPlacement(
        parent = transform,
        visible = visible,
        opacity = if (above && config.fadeAbovePrimary) 1f - fade else 1f,
        dimming = if (!above) 1f - fade else 1f,
    )
}

private fun DrawScope.drawPages(
    pages: List<SystemPage>,
    texts: List<Map<TextNode, TextBox>>,
    config: CarouselConfig,
    screen: EsdeScreen,
    viewCam: Float,
    cursor: Int,
    animating: Boolean,
    fade: Float,
    horizontal: Boolean,
    above: Boolean,
    layers: DrawLayers,
    selector: SelectorDraw,
    placement: StagePlacement?,
) {
    val count = pages.size
    if (count == 0) {
        return
    }
    var renderBefore = viewCam.toInt()
    var renderAfter = viewCam.toInt()
    if (animating) {
        renderBefore -= 1
        renderAfter += 1
    }
    val primaryZ = config.zIndex
    val nearest = Math.floorMod(viewCam.roundToInt(), count)
    for (i in renderBefore..renderAfter) {
        val index = Math.floorMod(i, count)
        if (!animating && index != cursor) {
            continue
        }
        val offset = i - viewCam
        val offsetX = if (horizontal) Affine.round(offset * screen.width) else 0f
        val offsetY = if (horizontal) 0f else Affine.round(offset * screen.height)
        val pageTransform = Affine.Identity.translate(offsetX, offsetY)
        val page = pages[index]
        val boxes = texts[index]
        val content = selector.contents[index]
        for (node in page.nodes) {
            val isAbove = node.zIndex > primaryZ
            if (isAbove != above) {
                continue
            }
            var shown: EsdeNode = node
            if (node is VideoNode) {
                val cursorVideo = index == cursor && i == layers.cursorSlot
                val image = content?.nodes?.get(node)
                val drawImage = image != null && layers.drawing && (!cursorVideo || selector.videoImageShown(node))
                if (cursorVideo && node in selector.playing) {
                    // The image goes under its video, in the layer before it.
                    if (drawImage) {
                        drawPlaced(node, image!!, boxes, pageTransform, animating, index, nearest, screen, above, fade, config, placement)
                    }
                    layers.passVideo()
                    continue
                }
                if (!drawImage) {
                    continue
                }
                shown = image!!
            } else if (node is SelectedNode) {
                shown = content?.nodes?.get(node) ?: continue
            }
            if (!layers.drawing) {
                continue
            }
            val shownBoxes = if (shown !== node) selector.boxes[index].orEmpty() else boxes
            drawPlaced(node, shown, shownBoxes, pageTransform, animating, index, nearest, screen, above, fade, config, placement)
        }
    }
}

/**
 * Draws [shown] where [node] goes (SystemView::renderElements): withinView and always nodes stay put while the systems slide,
 * betweenViews and always ones while the camera slides to or from a gamelist (and the carousel is still); a node with
 * renderDuringTransitions false isn't drawn during that slide.
 */
private fun DrawScope.drawPlaced(
    node: EsdeNode,
    shown: EsdeNode,
    boxes: Map<TextNode, TextBox>,
    pageTransform: Affine,
    animating: Boolean,
    index: Int,
    nearest: Int,
    screen: EsdeScreen,
    above: Boolean,
    fade: Float,
    config: CarouselConfig,
    placement: StagePlacement?,
) {
    if (placement?.hides(shown.renderDuringTransitions) == true) {
        return
    }
    var transform = pageTransform
    if (animating && (node.stationary == Stationary.ALWAYS || node.stationary == Stationary.WITHIN_VIEW)) {
        if (index != nearest) {
            return
        }
        transform = Affine.Identity
    } else if (!animating && placement.holds(node.stationary)) {
        transform = placement!!.onScreen
    }
    val dimming = if (!above) 1f - fade else 1f
    val opacity = if (above && config.fadeAbovePrimary) 1f - fade else 1f
    clipRect(transform.tx, transform.ty, transform.tx + screen.width, transform.ty + screen.height) {
        drawNode(shown, boxes, transform, dimming, opacity)
    }
}

internal fun DrawScope.drawNode(node: EsdeNode, boxes: Map<TextNode, TextBox>, parent: Affine, dimming: Float, opacity: Float) {
    when (node) {
        is ImageNode -> {
            val bitmap = node.bitmap ?: return
            esdeImage(
                node.transform(parent),
                bitmap,
                node.frame,
                ImagePaint(
                    color = node.color,
                    colorEnd = node.colorEnd,
                    gradientHorizontal = node.gradientHorizontal,
                    opacity = node.opacity * opacity,
                    saturation = node.saturation,
                    brightness = node.brightness,
                    dimming = dimming,
                    cornerRadius = node.cornerRadius,
                    flipX = node.flipX,
                    flipY = node.flipY,
                    linear = node.linearInterpolation,
                ),
                node.tile,
            )
        }
        is VideoNode, is SelectedNode -> Unit
        is AnimationNode -> {
            val bitmap = node.bitmap ?: return
            esdeImage(node.transform(parent), bitmap, node.frame, node.paint(opacity, dimming))
        }
        is TextNode -> {
            val box = boxes[node] ?: return
            val transform = EsdeTransforms.component(parent, node.pos, box.size, node.origin, 1f, node.rotation, node.rotationOrigin)
            esdeText(
                transform,
                box.layout,
                box.size,
                node.verticalAlignment,
                node.color,
                node.backgroundColor,
                node.backgroundMargins,
                node.backgroundCornerRadius,
                node.opacity * opacity,
                dimming,
            )
        }
    }
}
