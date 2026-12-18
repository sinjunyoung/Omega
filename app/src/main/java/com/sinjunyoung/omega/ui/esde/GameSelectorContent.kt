package com.sinjunyoung.omega.ui.esde

import com.sinjunyoung.omega.esde.DateText
import com.sinjunyoung.omega.esde.GameSelection
import com.sinjunyoung.omega.esde.GameSelector
import com.sinjunyoung.omega.esde.GameSelectorBinding
import com.sinjunyoung.omega.esde.GameSelectorSpec
import com.sinjunyoung.omega.esde.GamelistText
import com.sinjunyoung.omega.esde.LetterCase
import com.sinjunyoung.omega.esde.MetadataLabels
import com.sinjunyoung.omega.esde.ThemeElement
import com.sinjunyoung.omega.home.PlayStat
import com.sinjunyoung.omega.library.RomEntry
import java.io.File

/**
 * A system view element that shows a game a `<gameselector>` picked: an image with an imageType, a text with metadata or a
 * datetime. What it shows is made per selection ([SelectorContent]) and drawn in its place.
 */
class SelectedNode(
    override val zIndex: Float,
    override val stationary: Stationary,
    val binding: GameSelectorBinding,
    val kind: Kind,
) : EsdeNode() {
    override val renderDuringTransitions: Boolean get() = true

    sealed class Kind {
        class Image(val element: ThemeElement, val imageTypes: List<String>) : Kind()

        class Text(val template: TextNode, val metadata: String, val defaultValue: String?, val systemNameSuffix: Boolean, val suffixCase: LetterCase) : Kind()

        class Date(val template: TextNode, val metadata: String, val format: String, val defaultValue: String?, val relative: Boolean) : Kind()
    }
}

fun bindingOf(element: ThemeElement): GameSelectorBinding =
    GameSelectorBinding(element.string("gameselector"), element.uint("gameselectorEntry")?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0)

/** What one system page's selector elements show for the games its gameselectors picked. */
class SelectorContent(
    /** A [SelectedNode], or a [VideoNode] (its image), to the image or text node drawn in its place. */
    val nodes: Map<EsdeNode, EsdeNode>,
    /**
     * Videos whose gameselector found a game with a video to play: the game's own (a video folder beside it), else the
     * element's default video.
     */
    val videoPaths: Map<VideoNode, String>,
) {
    val videoGames: Set<VideoNode> get() = videoPaths.keys
}

object SelectorContents {
    /**
     * Refreshes [page]'s gameselectors (updateGameSelectors runs refreshGames for each when the system is selected).
     * [previous] is the last selection; [plays] the play database: lastplayed takes the played games last played first
     * (getChildrenLastPlayed), mostplayed those played at least once, most played first (getChildrenMostPlayed).
     */
    fun select(page: SystemPage, previous: Map<String, List<RomEntry>>, plays: Map<String, PlayStat>): Map<String, List<RomEntry>> {
        val games = page.system.games
        val lastPlayed by lazy { games.filter { plays[it.key]?.played == true }.sortedByDescending { plays.getValue(it.key).lastPlayed } }
        val mostPlayed by lazy { games.filter { (plays[it.key]?.playCount ?: 0) > 0 }.sortedByDescending { plays.getValue(it.key).playCount } }
        return page.selectors.associate { spec ->
            val played = when (spec.selection) {
                GameSelection.LAST_PLAYED -> lastPlayed
                GameSelection.MOST_PLAYED -> mostPlayed
                GameSelection.RANDOM -> emptyList()
            }
            spec.name to GameSelector.refresh(spec, games, played, previous[spec.name].orEmpty())
        }
    }

    /** Off the main thread: decodes images and reads game details. */
    fun build(
        page: SystemPage,
        selected: Map<String, List<RomEntry>>,
        favorites: Set<String>,
        gameData: EsdeGameData,
        assets: EsdeAssets,
        screen: EsdeScreen,
        labels: MetadataLabels,
    ): SelectorContent {
        val nodes = HashMap<EsdeNode, EsdeNode>()
        val videoPaths = HashMap<VideoNode, String>()
        fun gameFor(binding: GameSelectorBinding): RomEntry? {
            val spec: GameSelectorSpec = GameSelector.choose(page.selectors, binding) ?: return null
            return GameSelector.game(spec, selected[spec.name].orEmpty(), binding)
        }
        for (node in page.nodes) {
            when (node) {
                is SelectedNode -> {
                    val entry = gameFor(node.binding)
                    when (val kind = node.kind) {
                        // setImage with the game's media, else "" which shows the default image.
                        is SelectedNode.Kind.Image -> image(kind.element, kind.imageTypes, node.zIndex, entry, gameData, assets, screen)?.let { nodes[node] = it }
                        is SelectedNode.Kind.Text -> {
                            entry ?: continue
                            val meta = gameData.meta(page.system, entry, entry.key in favorites)
                            var value = GamelistText.value(kind.metadata, meta, labels, kind.defaultValue) ?: continue
                            if (kind.metadata == "name" && kind.systemNameSuffix && page.system.isCollection) {
                                value = GamelistText.withSystemSuffix(value, gameData.shortName(entry), kind.suffixCase)
                            }
                            nodes[node] = kind.template.withText(value)
                        }
                        is SelectedNode.Kind.Date -> {
                            entry ?: continue
                            val meta = gameData.meta(page.system, entry, entry.key in favorites)
                            val value = when (kind.metadata) {
                                "releasedate" -> meta.year?.let { DateText.format(kind.format, it, meta.month, meta.day) }
                                else -> DateText.lastPlayed(meta.lastPlayed, kind.relative, kind.format, labels, kind.defaultValue)
                            } ?: kind.defaultValue ?: continue
                            nodes[node] = kind.template.withText(value)
                        }
                    }
                }
                is VideoNode -> {
                    val binding = node.binding ?: continue
                    val entry = gameFor(binding)
                    if (entry != null) {
                        (gameData.video(entry)?.path ?: node.spec.defaultPath)?.let { videoPaths[node] = it }
                    }
                    val element = node.imageElement ?: continue
                    image(element, node.spec.imageTypes, node.zIndex, entry, gameData, assets, screen)?.let { nodes[node] = it }
                }
                else -> Unit
            }
        }
        return SelectorContent(nodes, videoPaths)
    }

    private fun image(element: ThemeElement, imageTypes: List<String>, zIndex: Float, entry: RomEntry?, gameData: EsdeGameData, assets: EsdeAssets, screen: EsdeScreen): ImageNode? {
        val path = entry?.let { gameData.media(imageTypes, it) } ?: element.path("default")?.takeIf { File(it).isFile } ?: return null
        return EsdeNodeFactory.image(element, screen, assets, zIndex, path)
    }
}
