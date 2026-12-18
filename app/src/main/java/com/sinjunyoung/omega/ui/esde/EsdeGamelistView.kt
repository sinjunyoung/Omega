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

private const val CONTROLLER_CHAR = "🎮"
private const val FAVORITE_CHAR = "★"

class BadgeImage(val position: Vec2, val size: Vec2, val bitmap: androidx.compose.ui.graphics.ImageBitmap)

/** What the gamelist shows for the selected game, by slot index. */
private class GameView(
    val key: String,
    val texts: Map<Int, TextNode>,
    val images: Map<Int, ImageNode>,
    val badges: Map<Int, List<BadgeImage>>,
    /** The game's own video (a video folder beside it), else null: its video elements then play the theme's default. */
    val video: String?,
)

@Composable
fun EsdeGamelistView(
    data: GamelistViewData,
    screen: EsdeScreen,
    assets: EsdeAssets,
    gameData: EsdeGameData,
    favorites: Set<String>,
    initialGame: String?,
    onCursor: (RomEntry) -> Unit,
    onLaunch: (RomEntry) -> Unit,
    onBack: () -> Unit,
    onFavorite: (RomEntry) -> Unit,
    onGameMenu: (RomEntry) -> Unit,
    onMenu: () -> Unit,
    onSystem: (Int) -> Unit,
    /** ES-DE's own icons (help, system status). */
    builtins: java.io.File? = null,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val games = data.system.games
    val primary = data.primary
    val labels = remember(context) { esdeLabels(context) }
    val currentOnCursor by rememberUpdatedState(onCursor)
    val initialIndex = remember(data) { games.indexOfFirst { it.key == initialGame }.coerceAtLeast(0) }

    val names = remember(data, favorites) {
        games.map { entry ->
            val letterCase = primary.letterCase.takeIf { it != LetterCase.UNDEFINED } ?: LetterCase.NONE
            val base = if (primary is GamelistPrimary.TextList) {
                GamelistText.listEntry(entry.displayTitle, entry.key in favorites, data.system.autoFavorites, primary.config.indicators, letterCase, FAVORITE_CHAR)
            } else {
                applyLetterCase(entry.displayTitle, letterCase)
            }
            if (data.system.isCollection && primary.systemNameSuffix) {
                GamelistText.withSystemSuffix(base, gameData.shortName(entry), primary.letterCaseSystemNameSuffix)
            } else {
                base
            }
        }
    }

    val grid = remember(data) { (primary as? GamelistPrimary.Grid)?.let { GridLayout(it.config, games.size) } }
    val list = remember(data) {
        when (primary) {
            // TextListComponent::onScroll leaves a scroll sound that's still playing alone while scrolling; the others restart it.
            is GamelistPrimary.TextList -> ListMotion(
                scope, games.size, initialIndex, ScrollRepeater.Quick, null,
                onCursor = { games.getOrNull(it)?.let(currentOnCursor) },
                onScroll = { scrolling -> NavigationSounds.play(NavSound.SCROLL, skipIfPlaying = scrolling) },
            )
            is GamelistPrimary.Grid -> ListMotion(
                scope, games.size, initialIndex, ScrollRepeater.Slow, grid,
                onCursor = { games.getOrNull(it)?.let(currentOnCursor) },
                onScroll = { NavigationSounds.play(NavSound.SCROLL) },
            )
            is GamelistPrimary.Carousel -> null
        }
    }
    val carousel = remember(data) {
        (primary as? GamelistPrimary.Carousel)?.let { config ->
            CarouselMotion(
                scope, games.size, config.config.instantItemTransitions, TransitionAnimation.INSTANT, config.config.fastScrolling,
                onCursor = { index -> games.getOrNull(index)?.let(currentOnCursor) },
                onScroll = { NavigationSounds.play(NavSound.SCROLL) },
            ).also { motion ->
                if (initialIndex != 0) {
                    motion.drag(initialIndex.toFloat(), sound = false)
                }
            }
        }
    }
    val cursor = list?.cursor ?: carousel?.cursor ?: 0
    val scrolling = list?.scrolling ?: carousel?.scrolling ?: false
    val selected = games.getOrNull(cursor)

    val staticBoxes = remember(data, measurer) {
        data.slots.filterIsInstance<GamelistSlot.Static>().mapNotNull { it.node as? TextNode }.associateWith { measureNode(measurer, density, it) }
    }
    val infoBoxes = remember(data, favorites, measurer) {
        val favoriteCount = games.count { it.key in favorites }
        data.slots.withIndex().mapNotNull { (index, slot) ->
            if (slot !is GamelistSlot.Info) {
                return@mapNotNull null
            }
            val text = GamelistText.gamelistInfo(games.size, favoriteCount, data.system.autoFavorites, CONTROLLER_CHAR, FAVORITE_CHAR)
            val node = slot.template.withText(text)
            index to (node to measureNode(measurer, density, node))
        }.toMap()
    }

    var gameView by remember(data) { mutableStateOf<GameView?>(null) }
    // Scraped media and text arriving for the selected game show without moving off it.
    val scraped by ScraperState.revision.collectAsState()
    LaunchedEffect(data, selected?.key, scrolling, favorites, scraped) {
        val entry = selected ?: return@LaunchedEffect
        if (scrolling) {
            return@LaunchedEffect
        }
        gameView = withContext(Dispatchers.IO) { buildGameView(data, entry, entry.key in favorites, gameData, assets, screen, labels) }
    }
    val gameBoxes = remember(gameView, measurer) { gameView?.texts?.mapValues { (_, node) -> measureNode(measurer, density, node) }.orEmpty() }

    val details = remember { Animatable(1f) }
    LaunchedEffect(scrolling) { details.animateTo(if (scrolling) 0f else 1f, tween(150)) }

    // Textlist: entry text, the selector and the scrolling of a selected name that is too long.
    val textList = primary as? GamelistPrimary.TextList
    val entryCache = remember(data, names, measurer) { HashMap<Int, TextLayoutResult>() }
    val entryStyle = remember(data) {
        textList?.config?.let { config ->
            with(density) {
                TextStyle(
                    fontFamily = assets.font(config.fontPath),
                    fontSize = config.fontSize.toSp(),
                    lineHeight = config.textHeight.toSp(),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                )
            }
        }
    }
    val entryLayout: (Int) -> TextLayoutResult = { index ->
        entryCache.getOrPut(index) {
            val config = textList!!.config
            val text = names.getOrElse(index) { "" }
            if (config.horizontalScrolling) {
                measurer.measure(text = text, style = entryStyle!!, softWrap = false, maxLines = 1)
            } else {
                measurer.measure(
                    text = text,
                    style = entryStyle!!,
                    overflow = TextOverflow.Ellipsis,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints(maxWidth = maxOf(1, config.textWidth.roundToInt())),
                )
            }
        }
    }
    var marqueeTime by remember(data) { mutableFloatStateOf(0f) }
    val marqueeSpeed = remember(data) {
        textList?.config?.let { config ->
            val reference = measurer.measure(text = "ABCDEFGHIJKLMNOPQRSTUVWXYZ", style = entryStyle!!, softWrap = false, maxLines = 1).size.width
            reference * 0.247f * config.horizontalScrollSpeed
        } ?: 0f
    }
    LaunchedEffect(data, cursor, scrolling) {
        marqueeTime = 0f
        val config = textList?.config ?: return@LaunchedEffect
        if (!config.horizontalScrolling || scrolling || games.isEmpty() || entryLayout(cursor).size.width <= config.textWidth) {
            return@LaunchedEffect
        }
        val start = withFrameMillis { it }
        while (isActive) {
            marqueeTime = (withFrameMillis { it } - start).toFloat()
        }
    }
    val selectorBitmap = remember(data) {
        when (primary) {
            is GamelistPrimary.TextList -> primary.config.selectorImagePath?.let { path ->
                sized(assets, path, Vec2(primary.config.selectorWidth, primary.config.selectorHeight), primary.config.selectorImageTile)
            }
            is GamelistPrimary.Grid -> primary.config.selectorImage?.let { sized(assets, it, primary.config.itemSize * primary.config.selectorRelativeScale, false) }
            else -> null
        }
    }
    val backgroundBitmap = remember(data) {
        (primary as? GamelistPrimary.Grid)?.config?.let { config -> config.backgroundImage?.let { sized(assets, it, config.itemSize * config.backgroundRelativeScale, false) } }
    }

    // Grid and carousel items: images load in the background around the cursor; until then the name is shown.
    val itemImages = remember(data) { mutableStateMapOf<Int, CarouselImage>() }
    val itemRequested = remember(data) { HashSet<Int>() }
    val itemTexts = remember(data, names, measurer) { HashMap<Int, TextBox>() }
    val window = when (primary) {
        is GamelistPrimary.Grid -> grid!!.columns * (ceil(grid.visibleRows).toInt() + 2)
        is GamelistPrimary.Carousel -> maxOf(primary.config.itemsBeforeCenter, primary.config.itemsAfterCenter, ceil(primary.config.maxItemCount).toInt()) + 2
        else -> 0
    }
    LaunchedEffect(data, cursor, scrolling) {
        if (window == 0 || scrolling) {
            return@LaunchedEffect
        }
        val wanted = (cursor - window..cursor + window).map { Math.floorMod(it, maxOf(1, games.size)) }.distinct().filter { it in games.indices && it !in itemRequested }
        itemRequested += wanted
        scope.launch {
            for (index in wanted) {
                val image = withContext(Dispatchers.IO) { itemImage(primary, games[index], gameData, assets, screen) }
                if (image != null) {
                    itemImages[index] = image
                }
            }
        }
    }
    val gridVisual: (Int) -> GridVisual = { index ->
        val config = (primary as GamelistPrimary.Grid).config
        itemImages[index]?.let { GridVisual(it, null) } ?: GridVisual(
            null,
            itemTexts.getOrPut(index) {
                EsdeTextLayout.measure(measurer, density, names.getOrElse(index) { "" }, assets.font(config.fontPath), config.fontSize, config.lineSpacing, HAlign.CENTER, config.itemSize * config.textRelativeScale)
            },
        )
    }
    val carouselVisuals: List<CarouselVisual> = remember(data, names, measurer) {
        val config = (primary as? GamelistPrimary.Carousel)?.config
        if (config == null) {
            emptyList()
        } else {
            object : AbstractList<CarouselVisual>() {
                override val size: Int get() = games.size

                override fun get(index: Int): CarouselVisual {
                    itemImages[index]?.let { return CarouselVisual(it, null) }
                    val text = itemTexts.getOrPut(index) {
                        EsdeTextLayout.measure(
                            measurer, density, names.getOrElse(index) { "" }, assets.font(config.fontPath), config.fontSize, config.lineSpacing,
                            config.itemHorizontalAlignment, config.scaledItemSize, config.textRelativeScale,
                        )
                    }
                    return CarouselVisual(null, text)
                }

                // Compose compares remembered lambda captures with equals; a list's equals would read every item.
                override fun equals(other: Any?): Boolean = this === other

                override fun hashCode(): Int = System.identityHashCode(this)
            }
        }
    }

    // The stage's view slide, for the elements held on the screen (stationary) or hidden (renderDuringTransitions).
    val placement = LocalStagePlacement.current

    val focusRequester = remember { FocusRequester() }
    val refocus = LocalEsdeRefocus.current
    LaunchedEffect(refocus) { runCatching { focusRequester.requestFocus() } }
    BackHandler(onBack = onBack)

    val carouselHorizontal = (primary as? GamelistPrimary.Carousel)?.config?.type.let { it == CarouselType.HORIZONTAL || it == CarouselType.HORIZONTAL_WHEEL }
    val carouselBack = if (carouselHorizontal) Key.DirectionLeft else Key.DirectionUp
    val carouselForward = if (carouselHorizontal) Key.DirectionRight else Key.DirectionDown
    val navigation: (Key) -> Int? = { key ->
        when (primary) {
            is GamelistPrimary.TextList -> when (key) {
                Key.DirectionUp -> -1
                Key.DirectionDown -> 1
                else -> null
            }
            is GamelistPrimary.Grid -> when (key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                Key.DirectionUp -> -grid!!.columns
                Key.DirectionDown -> grid!!.columns
                else -> null
            }
            is GamelistPrimary.Carousel -> when (key) {
                carouselBack -> -1
                carouselForward -> 1
                else -> null
            }
        }
    }
    fun jump(target: Int) {
        list?.jumpTo(target)
        carousel?.jumpTo(target)
    }

    // GamelistView::getHelpPrompts with Omega's buttons: L/R system, A select, B back, select options (the game menu),
    // Y favorites, and ViewController's start menu. Omega has no media viewer (X) or random game.
    val overlayHits = remember { OverlayHits() }
    val currentSelected by rememberUpdatedState(selected)
    val currentOnLaunch by rememberUpdatedState(onLaunch)
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnFavorite by rememberUpdatedState(onFavorite)
    val currentOnGameMenu by rememberUpdatedState(onGameMenu)
    val currentOnMenu by rememberUpdatedState(onMenu)
    val currentOnSystem by rememberUpdatedState(onSystem)
    val helpLabels = listOf(
        stringResource(R.string.esde_help_system), stringResource(R.string.esde_help_select), stringResource(R.string.esde_help_back),
        stringResource(R.string.esde_help_options), stringResource(R.string.esde_help_favorites), stringResource(R.string.esde_help_menu),
    )
    val prompts = remember(data, helpLabels) {
        val system = helpLabels[0]
        val select = helpLabels[1]
        val back = helpLabels[2]
        val options = helpLabels[3]
        val favorites = helpLabels[4]
        val menu = helpLabels[5]
        buildList {
            add(HelpAction(HelpPrompt("lr", system)) { currentOnSystem(1) })
            add(HelpAction(HelpPrompt("a", select)) { currentSelected?.let(currentOnLaunch) })
            add(HelpAction(HelpPrompt("b", back)) { currentOnBack() })
            add(HelpAction(HelpPrompt("back", options)) { currentSelected?.let(currentOnGameMenu) })
            // Only game systems have the favorites prompt (isGameSystem).
            if (data.system.kind == SystemKind.GAMES) {
                add(HelpAction(HelpPrompt("y", favorites)) { currentSelected?.let(currentOnFavorite) })
            }
            add(HelpAction(HelpPrompt("start", menu)) { currentOnMenu() })
        }
    }

    // Animations play from the start whenever the view is shown (GamelistView::onShow's resetComponent).
    val animations = remember(data) { data.slots.mapNotNull { (it as? GamelistSlot.Static)?.node as? AnimationNode } }
    AnimationTicker(animations)
    AnimationRelease(data) { animations }

    // Videos: static ones play while the view is shown; the game's restarts for each game once the cursor stops, after
    // the delay during which its image shows, as GamelistView::updateView does. The game's video is its own from a video
    // folder beside it, else the theme's default video; its players are made once the game's view has found it.
    val videoSlots = remember(data) { data.slots.withIndex().filter { it.value is GamelistSlot.Video }.map { it.index } }
    val staticPlayers = remember(data) {
        videoSlots.mapNotNull { index ->
            val slot = data.slots[index] as GamelistSlot.Video
            slot.spec.staticPath?.let { index to EsdeVideoPlayer(context, it, slot.spec, scope) }
        }.toMap()
    }
    val gameKey = if (scrolling) null else selected?.key
    val shownView = gameView?.takeIf { it.key == gameKey }
    val gamePlayers = remember(data, gameKey, shownView != null) {
        if (gameKey == null || shownView == null) {
            emptyMap()
        } else {
            videoSlots.mapNotNull { index ->
                val slot = data.slots[index] as GamelistSlot.Video
                if (slot.static) null else (shownView.video ?: slot.spec.defaultPath)?.let { index to EsdeVideoPlayer(context, it, slot.spec, scope) }
            }.toMap()
        }
    }
    val players = staticPlayers + gamePlayers
    players.values.forEach { player -> composeKey(player) { VideoLifecycle(player) } }
    LaunchedEffect(staticPlayers) {
        staticPlayers.values.forEach { it.start(if (it.spec.imageTypeNone) it.spec.startDelay else 0) }
    }
    val shownGame = gameView?.key
    LaunchedEffect(gamePlayers, shownGame) {
        if (gameKey == null || shownGame != gameKey) {
            return@LaunchedEffect
        }
        for ((index, player) in gamePlayers) {
            // startVideoPlayer waits out the delay only when there's an image to show meanwhile (or imageType none).
            val hasImage = gameView?.images?.containsKey(index) == true
            player.start(if (hasImage || player.spec.imageTypeNone) player.spec.startDelay else 0)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .onKeyEvent { event ->
                val repeat = event.nativeKeyEvent.repeatCount != 0
                val amount = navigation(event.key)
                when (event.type) {
                    KeyEventType.KeyDown -> when {
                        amount != null -> {
                            if (!repeat) {
                                list?.press(amount)
                                carousel?.press(amount)
                            }
                            true
                        }
                        repeat -> event.key in handledKeys
                        else -> when (event.key) {
                            Key.ButtonA, Key.Enter, Key.DirectionCenter, Key.NumPadEnter -> {
                                selected?.let(onLaunch)
                                true
                            }
                            Key.ButtonB, Key.Escape -> {
                                onBack()
                                true
                            }
                            Key.ButtonY -> {
                                selected?.let(onFavorite)
                                true
                            }
                            Key.ButtonSelect -> {
                                selected?.let(onGameMenu)
                                true
                            }
                            Key.ButtonStart, Key.Menu -> {
                                onMenu()
                                true
                            }
                            Key.ButtonL1 -> {
                                onSystem(-1)
                                true
                            }
                            Key.ButtonR1 -> {
                                onSystem(1)
                                true
                            }
                            Key.ButtonL2 -> {
                                jump(0)
                                true
                            }
                            Key.ButtonR2 -> {
                                jump(games.size - 1)
                                true
                            }
                            else -> false
                        }
                    }
                    KeyEventType.KeyUp -> when {
                        amount != null -> {
                            list?.release()
                            carousel?.release()
                            true
                        }
                        else -> event.key in handledKeys
                    }
                    else -> false
                }
            }
            .focusable()
            .pointerInput(data) {
                fun hit(x: Float, y: Float): Int? = when (primary) {
                    is GamelistPrimary.TextList -> TextListRenderer.hitTest(primary.config, games.size, list!!.cursor, x, y)
                    is GamelistPrimary.Grid -> GridRenderer.hitTest(grid!!, list!!.scrollPos, x, y)
                    is GamelistPrimary.Carousel -> {
                        val motion = carousel!!
                        val items = CarouselLayout.items(primary.config, motion.entryCam, games.size, motion.positiveDirection)
                        CarouselRenderer.hitTest(primary.config, carouselVisuals, items, x, y)
                    }
                }
                detectTapGestures(
                    onTap = { offset ->
                        // A help entry does what its button does.
                        if (overlayHits.tap(offset)) {
                            return@detectTapGestures
                        }
                        val index = hit(offset.x, offset.y) ?: return@detectTapGestures
                        val current = list?.cursor ?: carousel?.cursor
                        val settled = carousel?.animating != true
                        if (index == current && settled) {
                            games.getOrNull(index)?.let(onLaunch)
                        } else {
                            jump(index)
                        }
                    },
                    onLongPress = { offset ->
                        val index = hit(offset.x, offset.y)
                        if (index != null) {
                            jump(index)
                            games.getOrNull(index)?.let(onGameMenu)
                        } else {
                            onMenu()
                        }
                    },
                )
            }
            .pointerInput(data) {
                val tracker = VelocityTracker()
                var startCursor = 0
                var startCam = 0f
                var travelled = 0f
                val unit = when (primary) {
                    is GamelistPrimary.TextList -> primary.config.entrySize
                    is GamelistPrimary.Grid -> primary.config.itemSize.y + primary.config.itemSpacing.y
                    is GamelistPrimary.Carousel -> carouselDragUnit(primary)
                }.let { if (abs(it) < 1f) 1f else it }
                val horizontal = primary is GamelistPrimary.Carousel && carouselHorizontal
                detectDragGestures(
                    onDragStart = {
                        startCursor = list?.cursor ?: 0
                        startCam = carousel?.entryCam ?: 0f
                        travelled = 0f
                        tracker.resetTracking()
                    },
                    onDragEnd = {
                        val velocity = tracker.calculateVelocity()
                        val speed = (if (horizontal) velocity.x else velocity.y) / unit
                        if (list != null) {
                            list.fling(startCursor, -travelled / unit, -speed)
                        } else if (carousel != null) {
                            val cam = startCam - travelled / unit
                            carousel.settle(
                                when {
                                    speed > 2f -> floor(cam).toInt()
                                    speed < -2f -> ceil(cam).toInt()
                                    else -> cam.roundToInt()
                                },
                            )
                        }
                    },
                    onDragCancel = {
                        carousel?.let { it.settle(it.cursor) }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        travelled += if (horizontal) amount.x else amount.y
                        list?.dragTo(startCursor, -travelled / unit)
                        carousel?.drag(startCam - travelled / unit)
                    },
                )
            },
    ) {
        for (segment in 0..videoSlots.size) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                var passed = 0
                val alpha = details.value
                val view = gameView
                for ((index, slot) in data.slots.withIndex()) {
                    // GamelistView::render: a stationary element is drawn where it is on the screen while the camera
                    // slides; the gamelist left drops it in a gamelist to gamelist slide.
                    val skipped = placement.skips(slot.stationary, slot.renderDuringTransitions)
                    val parent = placement.parentFor(slot.stationary, Affine.Identity)
                    if (slot is GamelistSlot.Video) {
                        if (passed == segment && !skipped && videoImageShown(slot, players[index])) {
                            view?.images?.get(index)?.let { drawNode(it, emptyMap(), parent, 1f, alpha) }
                        }
                        passed++
                        continue
                    }
                    if (passed != segment || skipped) {
                        continue
                    }
                    translate(parent.tx, parent.ty) {
                        when (slot) {
                            is GamelistSlot.Video -> Unit
                            is GamelistSlot.Static -> drawNode(slot.node, staticBoxes, Affine.Identity, 1f, if (slot.scrollHide) alpha else 1f)
                            is GamelistSlot.GameImage -> view?.images?.get(index)?.let { drawNode(it, emptyMap(), Affine.Identity, 1f, alpha) }
                            is GamelistSlot.MetaText, is GamelistSlot.Date -> {
                                val node = view?.texts?.get(index)
                                val box = gameBoxes[index]
                                if (node != null && box != null) {
                                    drawTextBox(node, box, if (slot.scrollHide) alpha else 1f)
                                }
                            }
                            is GamelistSlot.Info -> infoBoxes[index]?.let { (node, box) -> drawTextBox(node, box, 1f) }
                            is GamelistSlot.Badges -> view?.badges?.get(index)?.let { drawBadges(slot.spec, it, alpha) }
                            is GamelistSlot.Primary -> when (primary) {
                                is GamelistPrimary.TextList -> with(TextListRenderer) {
                                    val config = primary.config
                                    val marquee = if (config.horizontalScrolling && games.isNotEmpty()) {
                                        val layout = entryLayout(list!!.cursor)
                                        TextScroll.offsets(marqueeTime, layout.size.width.toFloat(), config.textWidth, marqueeSpeed, config.horizontalScrollSpeed, config.horizontalScrollGap, config.horizontalScrollDelay)
                                    } else {
                                        0f to 0f
                                    }
                                    drawTextList(config, games.size, list!!.cursor, entryLayout, selectorBitmap, marquee, 1f)
                                }
                                is GamelistPrimary.Grid -> with(GridRenderer) {
                                    val motion = list!!
                                    drawGrid(grid!!, motion.cursor, motion.lastCursor, motion.scrollPos, motion.transition, motion.animating, gridVisual, backgroundBitmap, selectorBitmap, 1f)
                                }
                                is GamelistPrimary.Carousel -> {
                                    val motion = carousel!!
                                    val items = CarouselLayout.items(primary.config, motion.entryCam, games.size, motion.positiveDirection)
                                    clipRect(0f, 0f, size.width, size.height) {
                                        with(CarouselRenderer) { drawCarousel(primary.config, carouselVisuals, items, motion.cursor, Affine.Identity) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (segment < videoSlots.size) {
                val index = videoSlots[segment]
                val slot = data.slots[index] as GamelistSlot.Video
                players[index]?.let { player ->
                    composeKey(player) {
                        EsdeVideoLayer(player) {
                            VideoPlacement(
                                parent = placement.parentFor(slot.stationary, Affine.Identity),
                                visible = !placement.skips(slot.stationary, slot.renderDuringTransitions),
                                opacity = if (slot.scrollHide) details.value else 1f,
                                dimming = 1f,
                            )
                        }
                    }
                }
            }
        }

        EsdeOverlayLayer(data.overlays, prompts, screen, assets, builtins, overlayHits)
    }
}

/**
 * VideoComponent::renderStaticImage for a game video: the image shows when there's no video, during the start delay, and
 * after the last pass with onIterationsDone image.
 */
private fun videoImageShown(slot: GamelistSlot.Video, player: EsdeVideoPlayer?): Boolean = when {
    slot.static -> false
    player == null -> true
    player.done -> slot.spec.imageWhenDone
    !player.started -> slot.spec.showsImageDuringDelay
    else -> false
}

private val handledKeys = setOf(
    Key.ButtonA, Key.Enter, Key.DirectionCenter, Key.NumPadEnter, Key.ButtonB, Key.Escape, Key.ButtonY, Key.ButtonSelect, Key.ButtonStart, Key.Menu,
    Key.ButtonL1, Key.ButtonR1, Key.ButtonL2, Key.ButtonR2,
)

private fun carouselDragUnit(primary: GamelistPrimary.Carousel): Float {
    val config = primary.config
    return when (config.type) {
        CarouselType.HORIZONTAL -> (config.size.x - config.itemSize.x * config.maxItemCount) / config.maxItemCount + config.itemSize.x
        CarouselType.VERTICAL -> (config.size.y - config.itemSize.y * config.maxItemCount) / config.maxItemCount + config.itemSize.y
        else -> config.itemSize.y
    }
}

private fun measureNode(measurer: androidx.compose.ui.text.TextMeasurer, density: androidx.compose.ui.unit.Density, node: TextNode): TextBox =
    EsdeTextLayout.measure(measurer, density, node.displayText(), node.font, node.fontSize, node.lineSpacing, node.horizontalAlignment, node.sizeSpec)

private fun sized(assets: EsdeAssets, path: String, size: Vec2, tile: Boolean): SizedBitmap? {
    val natural = if (tile) {
        assets.sourceSize(path) ?: return null
    } else {
        size
    }
    return assets.bitmap(path, natural.x, natural.y)?.let { SizedBitmap(it, tile) }
}

private fun itemImage(primary: GamelistPrimary, entry: RomEntry, gameData: EsdeGameData, assets: EsdeAssets, screen: EsdeScreen): CarouselImage? = when (primary) {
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

private fun buildGameView(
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

private fun gameImage(slot: GamelistSlot.GameImage, entry: RomEntry, gameData: EsdeGameData, assets: EsdeAssets, screen: EsdeScreen): ImageNode? {
    val path = gameData.media(slot.imageTypes, entry) ?: slot.element.path("default")?.takeIf { java.io.File(it).isFile } ?: return null
    return EsdeNodeFactory.image(slot.element, screen, assets, slot.zIndex, path)
}

private fun DrawScope.drawBadges(spec: BadgeSpec, items: List<BadgeImage>, opacity: Float) {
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
