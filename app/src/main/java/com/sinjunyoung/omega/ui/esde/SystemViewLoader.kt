package com.sinjunyoung.omega.ui.esde

import android.util.Log
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ImageFit
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.ImageSizing
import com.sinjunyoung.omega.esde.SizeMode
import com.sinjunyoung.omega.esde.SystemVariables
import com.sinjunyoung.omega.esde.ThemeCapabilities
import com.sinjunyoung.omega.esde.ThemeChoices
import com.sinjunyoung.omega.esde.ThemeData
import com.sinjunyoung.omega.esde.ThemeException
import com.sinjunyoung.omega.esde.ThemeLoader
import com.sinjunyoung.omega.esde.ThemeSelection
import com.sinjunyoung.omega.esde.TransitionAnimation
import com.sinjunyoung.omega.esde.Vec2
import com.sinjunyoung.omega.esde.VideoSpec
import java.io.File

class CarouselImage(val bitmap: androidx.compose.ui.graphics.ImageBitmap, val frame: ImageFrame)

class SystemPage(
    val system: EsdeSystem,
    val theme: ThemeData,
    val nodes: List<EsdeNode>,
    val carouselImage: CarouselImage?,
    val carouselText: String,
)

class SystemViewData(
    val pages: List<SystemPage>,
    val carousel: CarouselConfig,
    val transition: TransitionAnimation,
    val selection: ThemeSelection,
    val transitionName: String?,
)

class GameCountText(val games: (Int) -> String, val favorites: (Int) -> String)

/** Theme files parsed once per system and kept, so a change to the game list doesn't parse them again. */
class EsdeThemeCache(val theme: EsdeTheme, choices: ThemeChoices, screen: EsdeScreen, locale: String, private val homePath: File) {
    val selection: ThemeSelection = ThemeSelection.resolve(theme.capabilities, choices, screen.width / screen.height, locale)
    val transitions: String = choices.transitions
    private val loaded = HashMap<String, ThemeData>()

    fun data(system: EsdeSystem): ThemeData {
        val key = "${system.kind}|${system.name}|${system.fullName}|${system.themeFolder}"
        synchronized(loaded) { loaded[key]?.let { return it } }
        val data = theme.themeFile(system.themeFolder)?.let { file ->
            try {
                ThemeLoader(theme.capabilities, selection, homePath) { Log.w(TAG, it) }
                    .load(file, SystemVariables.build(system.name, system.fullName, system.themeFolder, system.kind))
            } catch (e: ThemeException) {
                Log.w(TAG, "Theme for ${system.themeFolder} failed: ${e.message}")
                null
            }
        } ?: ThemeData.Empty
        synchronized(loaded) { loaded[key] = data }
        return data
    }

    /** The transitions set the theme or the user chose; its animations are looked up per view change. */
    fun transitionName(datas: List<ThemeData>): String? = when {
        transitions != "automatic" -> transitions
        else -> datas.firstNotNullOfOrNull { it.variantTransitions } ?: theme.capabilities.transitions.firstOrNull()?.name
    }

    private companion object {
        const val TAG = "OmegaTheme"
    }
}

object SystemViewLoader {
    fun load(
        cache: EsdeThemeCache,
        systems: List<EsdeSystem>,
        screen: EsdeScreen,
        assets: EsdeAssets,
        counts: GameCountText,
    ): SystemViewData {
        val capabilities = cache.theme.capabilities
        val selection = cache.selection
        val themes = systems.map { system -> system to cache.data(system) }

        val carouselElement = themes.firstNotNullOfOrNull { (_, data) ->
            data.elements("system").values.firstOrNull { it.type == "carousel" || it.type == "grid" || it.type == "textlist" }
        }
        val carousel = CarouselConfig.from(carouselElement?.takeIf { it.type == "carousel" }, screen.width, screen.height)

        val pages = themes.map { (system, data) ->
            val nodes = ArrayList<EsdeNode>()
            var staticImage: String? = null
            var defaultImage: String? = null
            var itemText: String? = null
            for (element in data.elements("system").values) {
                when (element.type) {
                    "carousel" -> {
                        staticImage = element.path("staticImage")
                        defaultImage = element.path("defaultImage")?.takeIf { File(it).isFile }
                        itemText = element.string("text")
                    }
                    "image" -> EsdeNodeFactory.image(element, screen, assets, 30f)?.let(nodes::add)
                    // SystemView plays a system's `path` video; without gameselectors a video has nothing else to show.
                    "video" -> if (element.bool("visible") != false) {
                        val spec = VideoSpec.from(element, screen.width, screen.height)
                        if (spec.staticPath != null) {
                            nodes += VideoNode(spec, stationaryOf(spec.stationary))
                        }
                    }
                    "text" -> {
                        if (element.has("metadata") || element.has("gameselector")) {
                            continue
                        }
                        val value = element.string("systemdata")?.let { systemdata(it, system, counts) }
                        EsdeNodeFactory.text(element, screen, assets, 40f, value)?.let(nodes::add)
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
            )
        }

        val transitionName = cache.transitionName(themes.map { it.second })
        val transition = transition(capabilities, transitionName, "systemToSystem")

        return SystemViewData(pages, carousel, transition, selection, transitionName)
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
