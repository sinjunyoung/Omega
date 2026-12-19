package com.sinjunyoung.omega.ui.esde

import android.util.Log
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.GameSelectorSpec
import com.sinjunyoung.omega.esde.GamelistText
import com.sinjunyoung.omega.esde.ImageFit
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.ImageSizing
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.SizeMode
import com.sinjunyoung.omega.esde.SystemVariables
import com.sinjunyoung.omega.esde.ThemeCapabilities
import com.sinjunyoung.omega.esde.ThemeChoices
import com.sinjunyoung.omega.esde.ThemeData
import com.sinjunyoung.omega.esde.ThemeDataCache
import com.sinjunyoung.omega.esde.ThemeException
import com.sinjunyoung.omega.esde.ThemeFiles
import com.sinjunyoung.omega.esde.ThemeLoader
import com.sinjunyoung.omega.esde.ThemeSelection
import com.sinjunyoung.omega.esde.TransitionAnimation
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.VideoSpec
import com.sinjunyoung.omega.esde.ViewOverlays
import com.sinjunyoung.omega.util.Digests
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class CarouselImage(val bitmap: androidx.compose.ui.graphics.ImageBitmap, val frame: ImageFrame)

class SystemPage(
    /** Swapped for the rescanned system when the library reloads without changing what the page shows. */
    system: EsdeSystem,
    val theme: ThemeData,
    val nodes: List<EsdeNode>,
    val carouselImage: CarouselImage?,
    val carouselText: String,
    /** The system's `<gameselector>` elements, in element order (the first is the fallback). */
    val selectors: List<GameSelectorSpec> = emptyList(),
    /** The system's helpsystem, clock and systemstatus elements. */
    val overlays: ViewOverlays? = null,
) {
    var system: EsdeSystem = system
        internal set
}

class SystemViewData(
    val pages: List<SystemPage>,
    val carousel: CarouselConfig,
    val transition: TransitionAnimation,
    val selection: ThemeSelection,
    val transitionName: String?,
    val cache: EsdeThemeCache,
)

class GameCountText(val games: (Int) -> String, val favorites: (Int) -> String)

/** Theme files parsed once per system and kept, so a change to the game list doesn't parse them again. */
class EsdeThemeCache(
    val theme: EsdeTheme,
    choices: ThemeChoices,
    screen: EsdeScreen,
    locale: String,
    private val homePath: File,
    /** Where parsed system themes are kept between starts ([ThemeDataCache]); null to always parse. */
    private val diskCache: File? = null,
) {
    val selection: ThemeSelection = ThemeSelection.resolve(theme.capabilities, choices, screen.width / screen.height, locale)
    val transitions: String = choices.transitions
    val files = ThemeFiles()

    // A load in progress is shared: the system view and the navigation sounds ask for the same systems at startup.
    private val loaded = ConcurrentHashMap<String, Lazy<ThemeData>>()

    fun data(system: EsdeSystem): ThemeData {
        val key = "${system.kind}|${system.name}|${system.fullName}|${system.themeFolder}"
        return loaded.getOrPut(key) { lazy(LazyThreadSafetyMode.SYNCHRONIZED) { load(system) } }.value
    }

    /** [data] for all [systems], several at a time. */
    fun dataAll(systems: List<EsdeSystem>): List<ThemeData> = EsdeParallel.map(systems, ::data)

    private val capabilitiesStamp = ThemeDataCache.stampOf(File(theme.directory, "capabilities.xml"))

    private fun load(system: EsdeSystem): ThemeData {
        val file = theme.themeFile(system.themeFolder) ?: return ThemeData.Empty
        val variables = SystemVariables.build(system.name, system.fullName, system.themeFolder, system.kind)
        // Everything the parse depends on besides the theme's files, which the cache entry checks itself.
        val key = listOf(CACHE_FORMAT, theme.directory.path, capabilitiesStamp, file.path, selection, homePath.path, variables).joinToString("\n")
        val cached = diskCache?.let { File(it, sha1(key) + ".bin") }
        cached?.let { ThemeDataCache.read(it, key, files::stamp) }?.let { return it }
        return try {
            val loader = ThemeLoader(theme.capabilities, selection, homePath, { Log.w(TAG, it) }, files)
            val data = loader.load(file, variables)
            cached?.let { target ->
                try {
                    ThemeDataCache.write(target, key, data, loader.dependencies)
                } catch (e: Exception) {
                    Log.w(TAG, "Theme cache for ${system.themeFolder} not written: ${e.message}")
                }
            }
            data
        } catch (e: ThemeException) {
            Log.w(TAG, "Theme for ${system.themeFolder} failed: ${e.message}")
            ThemeData.Empty
        } catch (e: Exception) {
            // Anything else the theme's files cause (an unreadable file, a value out of range) is this system's only.
            Log.w(TAG, "Theme for ${system.themeFolder} failed", e)
            ThemeData.Empty
        }
    }

    /** The transitions set the theme or the user chose; its animations are looked up per view change. */
    fun transitionName(datas: List<ThemeData>): String? = when {
        transitions != "automatic" -> transitions
        else -> datas.firstNotNullOfOrNull { it.variantTransitions } ?: theme.capabilities.transitions.firstOrNull()?.name
    }

    private companion object {
        const val TAG = "OmegaTheme"
        const val CACHE_FORMAT = 1

        fun sha1(text: String): String = Digests.hex("SHA-1", text)
    }
}

/** Maps a list on a few threads, keeping the order: theme loads and image decodes at startup are independent per system. */
object EsdeParallel {
    private val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    private val pool = java.util.concurrent.Executors.newFixedThreadPool(threads) { runnable -> Thread(runnable, "OmegaTheme").apply { isDaemon = true } }

    fun <T, R> map(items: List<T>, transform: (T) -> R): List<R> {
        if (items.size < 2 || Thread.currentThread().name == "OmegaTheme") {
            return items.map(transform)
        }
        val futures = items.map { item -> pool.submit(java.util.concurrent.Callable { transform(item) }) }
        return futures.map { future ->
            try {
                future.get()
            } catch (e: java.util.concurrent.ExecutionException) {
                throw e.cause ?: e
            }
        }
    }
}

object SystemViewLoader {
    /**
     * [previous] again when only the library behind it was reloaded (the start shows the stored library, then a rescan
     * shows it again): same theme, same systems, same game counts. Building it anew decodes every page's images again and
     * restarts the view and its videos.
     */
    fun reuse(previous: SystemViewData?, cache: EsdeThemeCache, systems: List<EsdeSystem>): SystemViewData? {
        if (previous == null || previous.cache !== cache || previous.pages.size != systems.size) {
            return null
        }
        if (previous.pages.zip(systems).any { (page, system) -> pageKey(page.system) != pageKey(system) }) {
            return null
        }
        previous.pages.zip(systems).forEach { (page, system) -> page.system = system }
        return previous
    }

    /** Decodes the images [load] left for later, the pages nearest [cursor] first. Off the main thread. */
    fun decodeRest(data: SystemViewData, cursor: Int, assets: EsdeAssets) {
        val count = data.pages.size
        val order = data.pages.indices.sortedBy { index ->
            val distance = Math.floorMod(index - cursor, count)
            minOf(distance, count - distance)
        }
        val started = android.os.SystemClock.uptimeMillis()
        EsdeParallel.map(order) { index ->
            for (node in data.pages[index].nodes) {
                when (node) {
                    is ImageNode -> node.decode(assets)
                    is AnimationNode -> node.decode()
                    else -> Unit
                }
            }
        }
        Log.i("OmegaStartup", "other system pages' images took ${android.os.SystemClock.uptimeMillis() - started} ms")
    }

    private fun pageKey(system: EsdeSystem): List<Any?> =
        listOf(system.id, system.kind, system.name, system.fullName, system.themeFolder, system.games.size, system.favorites, system.autoFavorites)

    fun load(
        cache: EsdeThemeCache,
        systems: List<EsdeSystem>,
        screen: EsdeScreen,
        assets: EsdeAssets,
        counts: GameCountText,
        firstPage: Int = 0,
    ): SystemViewData {
        val capabilities = cache.theme.capabilities
        val selection = cache.selection
        val themes = EsdeStartup.timed("system themes (${systems.size})") { systems.zip(cache.dataAll(systems)) }

        val carouselElement = themes.firstNotNullOfOrNull { (_, data) ->
            data.elements("system").values.firstOrNull { it.type == "carousel" || it.type == "grid" || it.type == "textlist" }
        }
        val carousel = CarouselConfig.from(carouselElement?.takeIf { it.type == "carousel" }, screen.width, screen.height)

        // Building a page decodes its images; the pages are built several at a time.
        val pagesStart = android.os.SystemClock.uptimeMillis()
        // Only the page shown first decodes its images now; [decodeRest] does the others once the view is up.
        val pages = EsdeParallel.map(themes.withIndex().toList()) { (index, theme) ->
            val (system, data) = theme
            val decode = index == firstPage
            val nodes = ArrayList<EsdeNode>()
            var staticImage: String? = null
            var defaultImage: String? = null
            var itemText: String? = null
            val elements = data.elements("system")
            val selectors = elements.filter { it.value.type == "gameselector" }.map { (key, element) -> GameSelectorSpec.from(key.removePrefix("gameselector_"), element) }
            for (element in elements.values) {
                when (element.type) {
                    "carousel" -> {
                        staticImage = element.path("staticImage")
                        defaultImage = element.path("defaultImage")?.takeIf { File(it).isFile }
                        itemText = element.string("text")
                    }
                    "image" -> {
                        val imageTypes = GamelistViewLoader.imageTypes(element.string("imageType"))
                        if (selectors.isNotEmpty() && imageTypes.isNotEmpty()) {
                            // updateGameSelectors sets these images, whether or not the selector found a game.
                            if (element.bool("visible") != false) {
                                nodes += SelectedNode(element.float("zIndex") ?: 30f, stationaryOf(element.string("stationary")), bindingOf(element), SelectedNode.Kind.Image(element, imageTypes))
                            }
                        } else {
                            EsdeNodeFactory.image(element, screen, assets, 30f, decode = decode)?.let(nodes::add)
                        }
                    }
                    "animation" -> AnimationNode.create(element, screen, decode)?.let(nodes::add)
                    // SystemView plays a system's `path` video; without gameselectors a video has nothing else to show.
                    "video" -> if (element.bool("visible") != false) {
                        val spec = VideoSpec.from(element, screen.width, screen.height)
                        if (spec.staticPath != null) {
                            nodes += VideoNode(spec, stationaryOf(spec.stationary))
                        } else if (selectors.isNotEmpty() && element.string("gameselector") != ":none:") {
                            // The selected game's own video, else the default video, and the image.
                            val image = if (spec.imageTypes.isNotEmpty() || spec.defaultImage != null) GamelistViewLoader.videoImage(element) else null
                            nodes += VideoNode(spec, stationaryOf(spec.stationary), bindingOf(element), image)
                        }
                    }
                    "text" -> {
                        val metadata = element.string("metadata")?.takeIf { !element.has("systemdata") }
                        if (metadata != null) {
                            // Without a gameselector nothing sets a metadata text.
                            if (selectors.isNotEmpty() && metadata in GamelistText.textMetadata) {
                                EsdeNodeFactory.text(element, screen, assets, 40f, "")?.let { template ->
                                    nodes += SelectedNode(
                                        template.zIndex, template.stationary, bindingOf(element),
                                        SelectedNode.Kind.Text(
                                            template, metadata, element.string("defaultValue")?.let { if (it == ":space:") " " else it },
                                            systemNameSuffix = element.bool("systemNameSuffix") != false,
                                            suffixCase = when (element.string("letterCaseSystemNameSuffix")) {
                                                "lowercase" -> LetterCase.LOWERCASE
                                                "capitalize" -> LetterCase.CAPITALIZE
                                                else -> LetterCase.UPPERCASE
                                            },
                                        ),
                                    )
                                }
                            }
                            continue
                        }
                        val value = element.string("systemdata")?.let { systemdata(it, system, counts) }
                        EsdeNodeFactory.text(element, screen, assets, 40f, value)?.let(nodes::add)
                    }
                    // Hidden until a gameselector sets it.
                    "datetime" -> {
                        val metadata = element.string("metadata")?.takeIf { it == "releasedate" || it == "lastplayed" }
                        if (selectors.isNotEmpty() && metadata != null) {
                            EsdeNodeFactory.text(element, screen, assets, 40f, "")?.let { template ->
                                nodes += SelectedNode(
                                    template.zIndex, template.stationary, bindingOf(element),
                                    SelectedNode.Kind.Date(
                                        template, metadata, element.string("format") ?: "%Y-%m-%d",
                                        element.string("defaultValue")?.let { if (it == ":space:") " " else it },
                                        relative = element.bool("displayRelative") ?: (metadata == "lastplayed"),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            val sorted = nodes.sortedBy { it.zIndex }
            SystemPage(
                system = system,
                theme = data,
                nodes = sorted,
                carouselImage = carouselImage(staticImage, defaultImage, carousel, screen, assets),
                carouselText = itemText ?: system.fullName,
                selectors = selectors,
                overlays = ViewOverlays.from(data, "system", screen.width, screen.height),
            )
        }

        Log.i("OmegaStartup", "system pages (${pages.size}, ${pages.sumOf { it.nodes.size }} elements) took ${android.os.SystemClock.uptimeMillis() - pagesStart} ms")
        val transitionName = cache.transitionName(themes.map { it.second })
        val transition = transition(capabilities, transitionName, "systemToSystem")

        return SystemViewData(pages, carousel, transition, selection, transitionName, cache)
    }

    fun transition(capabilities: ThemeCapabilities, transitionName: String?, kind: String): TransitionAnimation =
        capabilities.transitions.firstOrNull { it.name == transitionName }?.animations?.get(kind)
            ?: when (transitionName) {
                "builtin-slide" -> TransitionAnimation.SLIDE
                "builtin-fade" -> TransitionAnimation.FADE
                else -> TransitionAnimation.INSTANT
            }

    private fun systemdata(value: String, system: EsdeSystem, counts: GameCountText): String {
        val games = system.games.size
        return when (value) {
            "name" -> system.name
            "fullname" -> system.fullName
            "gamecount" -> if (system.autoFavorites) counts.games(games) else "${counts.games(games)} (${counts.favorites(system.favorites)})"
            "gamecountGames" -> counts.games(games)
            "gamecountGamesNoText" -> games.toString()
            "gamecountFavorites" -> counts.favorites(system.favorites)
            "gamecountFavoritesNoText" -> system.favorites.toString()
            else -> value
        }
    }

    private fun carouselImage(staticImage: String?, defaultImage: String?, config: CarouselConfig, screen: EsdeScreen, assets: EsdeAssets): CarouselImage? {
        val path = staticImage?.takeIf { File(it).isFile } ?: defaultImage ?: return null
        return EsdeImages.fitted(path, config.scaledItemSize, config.imageFit, config.imageCropPos, screen, assets)
    }
}

object EsdeImages {
    /** An image sized into [target] the way ES-DE's carousel and grid fit their items: contain, fill or cover. */
    fun fitted(path: String, target: Vec2, fit: ImageFit, cropPos: Vec2, screen: EsdeScreen, assets: EsdeAssets): CarouselImage? {
        val source = assets.sourceSize(path) ?: return null
        val mode = when (fit) {
            ImageFit.CONTAIN -> SizeMode.MAX
            ImageFit.FILL -> SizeMode.RESIZE
            ImageFit.COVER -> SizeMode.CROP
        }
        val frame = ImageSizing.frame(source, target, mode, cropPos, screen.width, screen.height)
        val raster = if (mode == SizeMode.CROP) {
            val factor = maxOf(target.x / source.x, target.y / source.y)
            Vec2(source.x * factor, source.y * factor)
        } else {
            frame.size
        }
        val bitmap = assets.bitmap(path, raster.x, raster.y) ?: return null
        return CarouselImage(bitmap, frame)
    }
}
