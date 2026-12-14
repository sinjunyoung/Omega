package com.sinjunyoung.omega.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameMarksTest {
    @Test
    fun historyKeepsMostRecentFirstAndCapsSize() {
        var marks = GameMarks()
        (1..25).forEach { marks = marks.played("g$it") }
        marks = marks.played("g10")
        assertEquals(GameMarks.HISTORY_SIZE, marks.history.size)
        assertEquals("g10", marks.history.first())
        assertEquals("g25", marks.history[1])
    }

    @Test
    fun favoritesToggleAndReorder() {
        val marks = GameMarks().toggleFavorite("a").toggleFavorite("b").toggleFavorite("c").moveFavorite("c", 0)
        assertEquals(listOf("c", "a", "b"), marks.favorites)
        val removed = marks.toggleFavorite("a")
        assertFalse(removed.isFavorite("a"))
        assertTrue(removed.isFavorite("b"))
    }

    @Test
    fun blankTitleClearsOverride() {
        val marks = GameMarks().retitle("a", " 드래곤 퀘스트 4 ").retitle("b", "X")
        assertEquals("드래곤 퀘스트 4", marks.titles["a"])
        assertEquals(mapOf("a" to "드래곤 퀘스트 4"), marks.retitle("b", null).titles)
    }

    @Test
    fun customCollectionsKeepGamesAndForget() {
        val marks = GameMarks().addCollection("c", "RPG").addToCollection("c", "a").addToCollection("c", "b").addToCollection("c", "a")
            .moveInCollection("c", "b", 0)
        assertEquals(listOf("b", "a"), marks.collection("c")?.games)
        assertEquals(listOf("b"), marks.forget("a").collection("c")?.games)
        assertEquals("액션", marks.renameCollection("c", "액션").collection("c")?.name)
        assertNull(marks.deleteCollection("c").collection("c"))
    }
}
