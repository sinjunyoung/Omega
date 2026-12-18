package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamelistLayoutTest {
    private fun element(type: String, vararg properties: Pair<String, Any>): ThemeElement =
        ThemeElement(type).apply { properties.forEach { (key, value) -> this.properties[key] = value } }

    @Test
    fun textListDefaultsFollowEsDe() {
        val config = TextListConfig.from(null, 1920f, 1080f)
        assertEquals(Vec2(0f, 108f), config.pos)
        assertEquals(Vec2(1920f, 864f), config.size)
        assertEquals(48.6f, config.fontSize, 0.001f)
        assertEquals(config.size.x, config.selectorWidth, 0f)
        assertEquals(48.6f * 1.5f, config.selectorHeight, 0.001f)
        assertEquals(0x0000FFFFL, config.selectedColor)
    }

    @Test
    fun textListWindowKeepsCursorCentered() {
        val config = TextListConfig.from(element("textlist", "size" to Vec2(0.5f, 0.5f), "fontSize" to 0.05f, "lineSpacing" to 2f), 1000f, 1000f)
        assertEquals(5, config.screenCount())
        assertEquals(0, config.startEntry(1, 100))
        assertEquals(8, config.startEntry(10, 100))
        assertEquals(95, config.startEntry(99, 100))
        assertEquals(0, config.startEntry(2, 3))
    }

    @Test
    fun textListAlignmentRespectsMargins() {
        val config = TextListConfig.from(element("textlist", "size" to Vec2(0.5f, 0.5f), "horizontalAlignment" to "right", "horizontalMargin" to 0.01f), 1000f, 1000f)
        assertEquals(500f - 100f - 10f, config.entryX(100f), 0.001f)
        assertEquals(10f, config.entryX(600f), 0.001f)
        val centered = config.copy(alignment = HAlign.CENTER)
        assertEquals(200f, centered.entryX(100f), 0.001f)
    }

    @Test
    fun gridComputesColumnsAndVisibleRows() {
        val config = GridConfig.from(element("grid", "size" to Vec2(1f, 0.8f), "itemSize" to Vec2(0.15f, 0.25f)), 1920f, 1080f)
        val layout = GridLayout(config, 20)
        assertEquals(6, layout.columns)
        assertEquals(4, layout.rows)
        assertEquals(3f, layout.visibleRows, 0f)
        val first = layout.center(0)
        assertEquals(config.horizontalMargin + 144f, first.x, 0.01f)
        assertEquals(config.verticalMargin + 135f, first.y, 0.01f)
        assertEquals(0f, layout.endRow(17), 0f)
        assertEquals(1f, layout.endRow(18), 0f)
    }

    @Test
    fun gridItemSizeMinusOneKeepsSquareItems() {
        val config = GridConfig.from(element("grid", "itemSize" to Vec2(-1f, 0.2f), "itemSpacing" to Vec2(0.01f, -1f)), 1000f, 500f)
        assertEquals(Vec2(100f, 100f), config.itemSize)
        assertEquals(Vec2(10f, 10f), config.itemSpacing)
    }

    @Test
    fun gridNavigationBlocksPartialRows() {
        assertTrue(ListScroll.step(1, -4, 10, 0, 4, 3).stop)
        val down = ListScroll.step(5, 4, 10, 0, 4, 3)
        assertFalse(down.stop)
        assertEquals(9, down.cursor)
        assertTrue(ListScroll.step(8, 4, 10, 0, 4, 3).stop)
        assertTrue(ListScroll.step(9, 4, 12, 0, 4, 3).stop)
    }

    @Test
    fun singleStepsWrapButHeldScrollStops() {
        assertEquals(9, ListScroll.step(0, -1, 10, 0).cursor)
        val held = ListScroll.step(0, -1, 10, 1)
        assertEquals(0, held.cursor)
        assertTrue(held.stop)
        assertEquals(9, ListScroll.step(5, 10, 10, 0).cursor)
    }

    @Test
    fun horizontalScrollWaitsThenLoops() {
        val (start, _) = TextScroll.offsets(1000f, 300f, 100f, 50f, 1f, 1.5f, 3000f)
        assertEquals(0f, start, 0f)
        val (moving, _) = TextScroll.offsets(4000f, 300f, 100f, 50f, 1f, 1.5f, 3000f)
        assertEquals(50f, moving, 0.01f)
        assertEquals(0f to 0f, TextScroll.offsets(4000f, 80f, 100f, 50f, 1f, 1.5f, 3000f))
    }

    @Test
    fun metadataHidesMissingValues() {
        val game = GameMeta("Rockman", "rockman.nes", "rockman", "famicom", "패미컴", "famicom", "패미컴", favorite = true, developer = "Capcom", year = 1987)
        val labels = MetadataLabels("예", "아니요")
        assertEquals("Capcom", GamelistText.value("developer", game, labels))
        assertNull(GamelistText.value("publisher", game, labels))
        assertEquals("-", GamelistText.value("publisher", game, labels, "-"))
        assertNull(GamelistText.value("description", game, labels, "-"))
        assertEquals("예", GamelistText.value("favorite", game, labels))
        assertNull(GamelistText.value("completed", game, labels))
        assertEquals("", GamelistText.value("customCollectionNameGames", game, labels))
        assertEquals("rockman.nes", GamelistText.value("physicalNameExtension", game, labels))
    }

    @Test
    fun listEntriesGetIndicatorsAndSuffix() {
        assertEquals("★  ROCKMAN", GamelistText.listEntry("Rockman", true, false, Indicators.SYMBOLS, LetterCase.UPPERCASE, "★"))
        assertEquals("* Rockman", GamelistText.listEntry("Rockman", true, false, Indicators.ASCII, LetterCase.NONE, "★"))
        assertEquals("Rockman", GamelistText.listEntry("Rockman", true, true, Indicators.SYMBOLS, LetterCase.NONE, "★"))
        assertEquals("Rockman [FC]", GamelistText.withSystemSuffix("Rockman", "fc", LetterCase.UPPERCASE))
        assertEquals("C 12  F 3", GamelistText.gamelistInfo(12, 3, false, "C", "F"))
        assertEquals("C 12", GamelistText.gamelistInfo(12, 3, true, "C", "F"))
    }

    @Test
    fun releaseDateWithoutMonthShowsYear() {
        assertEquals("1987", DateText.format("%Y-%m-%d", 1987, null, null))
        assertEquals("1987-03-05", DateText.format("%Y-%m-%d", 1987, 3, 5))
        assertEquals("Mar 05, 87", DateText.format("%b %d, %y", 1987, 3, 5))
    }

    @Test
    fun imageTypesAreValidated() {
        assertEquals(listOf("cover", "marquee"), GridConfig.imageTypes("cover, marquee, screenshot"))
        assertEquals(emptyList<String>(), GridConfig.imageTypes("cover cover"))
        assertEquals(emptyList<String>(), GridConfig.imageTypes("box"))
    }

    @Test
    fun badgeSlotsExpandAll() {
        assertEquals(listOf("favorite") + BadgeSlots.all.filter { it != "favorite" }, BadgeSlots.parse("favorite all"))
        assertEquals(listOf("favorite", "broken"), BadgeSlots.parse("favorite, unknown broken"))
    }

    @Test
    fun flexboxCentersSingleRow() {
        val config = FlexboxConfig(size = Vec2(400f, 100f), alignment = HAlign.CENTER, lines = 2, itemsPerLine = 4, itemMargin = Vec2(10f, 10f))
        val items = Flexbox.layout(config, 4, listOf(Vec2(64f, 64f), Vec2(64f, 64f)), 1000f, 1000f)
        assertEquals(2, items.size)
        assertEquals(Vec2(45f, 45f), items[0].size)
        val total = items[1].position.x + items[1].size.x - items[0].position.x
        assertEquals(400f / 2f, items[0].position.x + total / 2f, 1f)
        assertEquals(0f, items[0].position.y, 0f)
    }
}
