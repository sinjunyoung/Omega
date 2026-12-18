package com.sinjunyoung.omega.esde

import kotlin.random.Random

enum class GameSelection { RANDOM, LAST_PLAYED, MOST_PLAYED }

/** A `<gameselector>` of the system view, as GameSelectorComponent::applyTheme reads it. */
class GameSelectorSpec(
    /** The element name without "gameselector_", matched by other elements' `gameselector` property. */
    val name: String,
    val selection: GameSelection,
    val gameCount: Int,
    val allowDuplicates: Boolean,
) {
    companion object {
        fun from(name: String, element: ThemeElement): GameSelectorSpec = GameSelectorSpec(
            name = name,
            selection = when (element.string("selection")) {
                "lastplayed" -> GameSelection.LAST_PLAYED
                "mostplayed" -> GameSelection.MOST_PLAYED
                else -> GameSelection.RANDOM
            },
            gameCount = element.uint("gameCount")?.coerceIn(1L, 30L)?.toInt() ?: 1,
            allowDuplicates = element.bool("allowDuplicates") == true,
        )
    }
}

/** Which gameselector, and which of its games, an image, video, text or datetime element shows. */
class GameSelectorBinding(
    /** The `gameselector` property; null when not set. */
    val selector: String?,
    /** The `gameselectorEntry` property. */
    val entry: Int,
)

object GameSelector {
    /**
     * SystemView::updateGameSelectors' choice of selector for an element: the only one, else the one named by the element,
     * else (no name, or a name no selector has) the first. Null when the system has none.
     */
    fun choose(selectors: List<GameSelectorSpec>, binding: GameSelectorBinding): GameSelectorSpec? = when {
        selectors.isEmpty() -> null
        selectors.size == 1 -> selectors.first()
        else -> selectors.firstOrNull { it.name == binding.selector } ?: selectors.first()
    }

    /** The game of [selected] (the selector's games) the element shows, clamped to the selector's gameCount; null if too few. */
    fun <T> game(spec: GameSelectorSpec, selected: List<T>, binding: GameSelectorBinding): T? =
        selected.getOrNull(binding.entry.coerceIn(0, spec.gameCount - 1))

    /**
     * GameSelectorComponent::refreshGames. [games] are the system's games; [played] its played games, most recent first
     * for lastplayed and most played first for mostplayed; [previous] the last selection, so that a random selection of one
     * game doesn't pick the same game again.
     */
    fun <T> refresh(spec: GameSelectorSpec, games: List<T>, played: List<T>, previous: List<T>, random: Random = Random): List<T> {
        val selected = ArrayList<T>()
        when (spec.selection) {
            GameSelection.RANDOM -> {
                val lastGame = if (spec.gameCount == 1) previous.firstOrNull() else null
                var tries = if (games.size < 6) 12 else 8
                var i = 0
                while (i < spec.gameCount) {
                    if (games.isEmpty()) {
                        break
                    }
                    if (!spec.allowDuplicates && games.size == selected.size) {
                        break
                    }
                    val game = if (spec.gameCount > 1 || lastGame == null || games.size == 1) {
                        randomGame(games, null, random)
                    } else {
                        randomGame(games, lastGame, random)
                    }
                    if (game != null && game in selected) {
                        if (tries > 0) {
                            tries--
                        } else {
                            if (spec.allowDuplicates) {
                                selected += game
                            }
                            i++
                        }
                        continue
                    }
                    if (game != null) {
                        selected += game
                    }
                    i++
                }
            }
            GameSelection.LAST_PLAYED, GameSelection.MOST_PLAYED -> {
                for (game in played) {
                    if (game !in games) {
                        continue
                    }
                    selected += game
                    if (selected.size == spec.gameCount) {
                        break
                    }
                }
            }
        }
        return selected
    }

    /** SystemData::getRandomGame in gameselector mode: any game but [current]; with one game, that game unless it's [current]. */
    private fun <T> randomGame(games: List<T>, current: T?, random: Random): T? {
        if (current == null && games.size == 1) {
            return games.first()
        }
        if (games.size < 2) {
            return null
        }
        while (true) {
            val game = games[random.nextInt(games.size)]
            if (current == null || game != current) {
                return game
            }
        }
    }
}
