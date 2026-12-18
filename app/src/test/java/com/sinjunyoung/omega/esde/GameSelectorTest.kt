package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class GameSelectorTest {
    private fun spec(selection: GameSelection = GameSelection.RANDOM, count: Int = 1, duplicates: Boolean = false, name: String = "a") =
        GameSelectorSpec(name, selection, count, duplicates)

    @Test
    fun readsElement() {
        val element = ThemeElement("gameselector")
        element.properties["selection"] = "mostplayed"
        element.properties["gameCount"] = 99L
        element.properties["allowDuplicates"] = true
        val spec = GameSelectorSpec.from("covers", element)
        assertEquals("covers", spec.name)
        assertEquals(GameSelection.MOST_PLAYED, spec.selection)
        assertEquals(30, spec.gameCount)
        assertTrue(spec.allowDuplicates)
        element.properties["selection"] = "bogus"
        assertEquals(GameSelection.RANDOM, GameSelectorSpec.from("x", element).selection)
    }

    @Test
    fun randomPicksDistinctGames() {
        val games = (1..10).toList()
        repeat(50) { seed ->
            val picked = GameSelector.refresh(spec(count = 5), games, emptyList(), emptyList(), Random(seed))
            assertEquals(5, picked.size)
            assertEquals(5, picked.toSet().size)
        }
    }

    @Test
    fun randomStopsAtGameCountWithoutDuplicates() {
        assertEquals(setOf(1, 2, 3), GameSelector.refresh(spec(count = 5), listOf(1, 2, 3), emptyList(), emptyList(), Random(1)).toSet())
        assertEquals(emptyList<Int>(), GameSelector.refresh(spec(count = 3), emptyList<Int>(), emptyList(), emptyList()))
    }

    @Test
    fun randomFillsWithDuplicatesWhenAllowed() {
        val picked = GameSelector.refresh(spec(count = 5, duplicates = true), listOf(1, 2, 3), emptyList(), emptyList(), Random(7))
        assertEquals(5, picked.size)
        assertEquals(setOf(1, 2, 3), picked.take(3).toSet())
    }

    @Test
    fun singleRandomGameChangesEachTime() {
        repeat(50) { seed ->
            val picked = GameSelector.refresh(spec(), listOf(1, 2), emptyList(), listOf(1), Random(seed))
            assertEquals(listOf(2), picked)
        }
        // With one game it stays.
        assertEquals(listOf(1), GameSelector.refresh(spec(), listOf(1), emptyList(), listOf(1)))
    }

    @Test
    fun lastPlayedKeepsHistoryOrderWithinSystem() {
        val picked = GameSelector.refresh(spec(GameSelection.LAST_PLAYED, count = 2), listOf(1, 2, 3, 4), listOf(9, 3, 1, 4), emptyList())
        assertEquals(listOf(3, 1), picked)
    }

    @Test
    fun chooseAndEntry() {
        val first = spec(name = "first", count = 3)
        val second = spec(name = "second")
        assertNull(GameSelector.choose(emptyList(), GameSelectorBinding(null, 0)))
        assertEquals(first, GameSelector.choose(listOf(first), GameSelectorBinding("second", 0)))
        assertEquals(second, GameSelector.choose(listOf(first, second), GameSelectorBinding("second", 0)))
        assertEquals(first, GameSelector.choose(listOf(first, second), GameSelectorBinding("missing", 0)))
        assertEquals(first, GameSelector.choose(listOf(first, second), GameSelectorBinding(null, 0)))
        // gameselectorEntry is clamped to the selector's gameCount, then needs that many games.
        assertEquals(30, GameSelector.game(first, listOf(10, 20, 30), GameSelectorBinding(null, 7)))
        assertNull(GameSelector.game(first, listOf(10), GameSelectorBinding(null, 2)))
        assertNotEquals(null, GameSelector.game(first, listOf(10), GameSelectorBinding(null, 0)))
    }
}
