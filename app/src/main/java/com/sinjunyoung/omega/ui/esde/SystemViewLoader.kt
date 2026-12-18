package com.sinjunyoung.omega.ui.esde

import android.util.Log
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.esde.CarouselConfig
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.ImageFit
import com.sinjunyoung.omega.esde.ImageFrame
import com.sinjunyoung.omega.esde.ImageSizing
import com.sinjunyoung.omega.esde.SizeMode
import com.sinjunyoung.omega.esde.SystemKind
import com.sinjunyoung.omega.esde.SystemVariables
import com.sinjunyoung.omega.esde.ThemeChoices
import com.sinjunyoung.omega.esde.ThemeData
import com.sinjunyoung.omega.esde.ThemeException
import com.sinjunyoung.omega.esde.ThemeLoader
import com.sinjunyoung.omega.esde.ThemeSelection
import com.sinjunyoung.omega.esde.TransitionAnimation
import com.sinjunyoung.omega.esde.Vec2
import java.io.File

data class SystemSummary(val system: GameSystem, val fullName: String, val games: Int, val favorites: Int)

class CarouselImage(val bitmap: androidx.compose.ui.graphics.ImageBitmap, val frame: ImageFrame)

class SystemPage(
    val summary: SystemSummary,
    val folder: String,
    val nodes: List<EsdeNode>,
    val carouselImage: CarouselImage?,
    val carouselText: String,
)

class SystemViewData(
    val pages: List<SystemPage>,
    val carousel: CarouselConfig,
    val transition: TransitionAnimation,
    val selection: ThemeSelection,
)

class GameCountText(val games: (Int) -> String, val favorites: (Int) -> String)

object SystemViewLoader {
    private const val TAG = "OmegaTheme"

    fun load(
        theme: EsdeTheme,
        choices: ThemeChoices,
        systems: List<SystemSummary>,
        screen: EsdeScreen,
        assets: EsdeAssets,
        locale: String,
        homePath: File,
        counts: GameCountText,
    ): SystemViewData {
        val capabilities = theme.capabilities
        val selection = ThemeSelection.resolve(capabilities, choices, screen.width / screen.height, locale)
        val themes = systems.map { summary ->
            val folder = EsdeSystemNames.folder(summary.system)
            val data = theme.themeFile(folder)?.let { file ->
                try {
                    ThemeLoader(capabilities, selection, homePath) { Log.w(TAG, it) }
                        .load(file, SystemVariables.build(folder, summary.fullName, folder, SystemKind.GAMES))
                } catch (e: ThemeException) {
                    Log.w(TAG, "Theme for $folder failed: ${e.message}")
                    null
                }
            } ?: ThemeData.Empty
            Triple(summary, folder, data)
        }

        val carouselElement = themes.firstNotNullOfOrNull { (_, _, data) ->
            data.elements("system").values.firstOrNull { it.type == "carousel" || it.type == "grid" || it.type == "textlist" }
        }
        val carousel = CarouselConfig.from(carouselElement?.takeIf { it.type == "carousel" }, screen.width, screen.height)

        val pages = themes.map { (summary, folder, data) ->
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
                    "text" -> {
                        if (element.has("metadata") || element.has("gameselector")) {
                            continue
                        }
                        val value = element.string("systemdata")?.let { systemdata(it, summary, folder, counts) }
                        EsdeNodeFactory.text(element, screen, assets, 40f, value)?.let(nodes::add)
                    }
                }
            }
            val sorted = nodes.sortedBy { it.zIndex }
            SystemPage(
                summary = summary,
                folder = folder,
                nodes = sorted,
                carouselImage = carouselImage(staticImage, defaultImage, carousel, screen, assets),
                carouselText = itemText ?: summary.fullName,
            )
        }

        val transitionName = when {
            choices.transitions != "automatic" -> choices.transitions
            else -> themes.firstNotNullOfOrNull { it.third.variantTransitions } ?: capabilities.transitions.firstOrNull()?.name
        }
        val transition = capabilities.transitions.firstOrNull { it.name == transitionName }?.animations?.get("systemToSystem")
            ?: when (transitionName) {
                "builtin-slide" -> TransitionAnimation.SLIDE
                "builtin-fade" -> TransitionAnimation.FADE
                else -> TransitionAnimation.INSTANT
            }

        return SystemViewData(pages, carousel, transition, selection)
    }

    private fun systemdata(value: String, summary: SystemSummary, folder: String, counts: GameCountText): String = when (value) {
        "name" -> folder
        "fullname" -> summary.fullName
        "gamecount" -> "${counts.games(summary.games)} (${counts.favorites(summary.favorites)})"
        "gamecountGames" -> counts.games(summary.games)
        "gamecountGamesNoText" -> summary.games.toString()
        "gamecountFavorites" -> counts.favorites(summary.favorites)
        "gamecountFavoritesNoText" -> summary.favorites.toString()
        else -> value
    }

    private fun carouselImage(staticImage: String?, defaultImage: String?, config: CarouselConfig, screen: EsdeScreen, assets: EsdeAssets): CarouselImage? {
        val path = staticImage?.takeIf { File(it).isFile } ?: defaultImage ?: return null
        val source = assets.sourceSize(path) ?: return null
        val target = config.scaledItemSize
        val mode = when (config.imageFit) {
            ImageFit.CONTAIN -> SizeMode.MAX
            ImageFit.FILL -> SizeMode.RESIZE
            ImageFit.COVER -> SizeMode.CROP
        }
        val frame = ImageSizing.frame(source, target, mode, config.imageCropPos, screen.width, screen.height)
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
