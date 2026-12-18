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
import androidx.compose.ui.text.rememberTextMeasurer
import com.sinjunyoung.omega.esde.Affine
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.CarouselLayout
import com.sinjunyoung.omega.esde.CarouselType
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.applyLetterCase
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
    initialCursor: Int,
    onCursor: (Int) -> Unit,
    onOpen: (SystemPage) -> Unit,
    onSystemMenu: (SystemPage) -> Unit,
    onMenu: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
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

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
        withFrameNanos { }
        EsdeStartup.mark("system view drawn")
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
        val videos = remember(data, cursor) { pages.getOrNull(cursor)?.nodes?.filterIsInstance<VideoNode>().orEmpty() }
        val players = remember(data, cursor) { videos.map { EsdeVideoPlayer(context, it.spec.staticPath!!, it.spec, scope) } }
        players.forEach { player -> composeKey(player) { VideoLifecycle(player) } }
        // The selected system's animations play from the start (onCursorChanged's resetComponent); the system left keeps
        // the frame it was at (onTransition's setPauseAnimation).
        val animations = remember(data, cursor) { pages.getOrNull(cursor)?.nodes?.filterIsInstance<AnimationNode>().orEmpty() }
        AnimationTicker(animations)
        AnimationRelease(data) { pages.flatMap { it.nodes.filterIsInstance<AnimationNode>() } }
        // SystemView::update doesn't update the videos while the carousel scrolls with a held key.
        val scrolling = motion.scrolling
        LaunchedEffect(players, scrolling) {
            if (!scrolling) {
                players.forEach { it.start(if (it.spec.imageTypeNone) it.spec.startDelay else 0) }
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
                drawPages(pages, pageTexts, config, screen, viewCam, motion.cursor, animating, fade, horizontal, above = false, layers)
                if (layers.drawing) {
                    clipRect(0f, 0f, size.width, size.height) {
                        with(CarouselRenderer) { drawCarousel(config, visuals, items, motion.cursor, Affine.Identity) }
                    }
                }
                drawPages(pages, pageTexts, config, screen, viewCam, motion.cursor, animating, fade, horizontal, above = true, layers)
            }
            if (segment < videos.size) {
                val node = videos[segment]
                composeKey(players[segment]) {
                    EsdeVideoLayer(players[segment]) { videoPlacement(node, config, screen, pages.size, motion, horizontal) }
                }
            }
        }
    }
}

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

private fun videoPlacement(node: VideoNode, config: CarouselConfig, screen: EsdeScreen, count: Int, motion: CarouselMotion, horizontal: Boolean): VideoPlacement? {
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
        for (node in page.nodes) {
            val isAbove = node.zIndex > primaryZ
            if (isAbove != above) {
                continue
            }
            if (node is VideoNode) {
                if (index == cursor && i == layers.cursorSlot) {
                    layers.passVideo()
                }
                continue
            }
            if (!layers.drawing) {
                continue
            }
            var transform = pageTransform
            if (animating && (node.stationary == Stationary.ALWAYS || node.stationary == Stationary.WITHIN_VIEW)) {
                if (index != nearest) {
                    continue
                }
                transform = Affine.Identity
            }
            val dimming = if (!above) 1f - fade else 1f
            val opacity = if (above && config.fadeAbovePrimary) 1f - fade else 1f
            clipRect(transform.tx, transform.ty, transform.tx + screen.width, transform.ty + screen.height) {
                drawNode(node, boxes, transform, dimming, opacity)
            }
        }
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
        is VideoNode -> Unit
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
