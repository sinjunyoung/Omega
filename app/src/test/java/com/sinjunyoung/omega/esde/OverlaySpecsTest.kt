package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class OverlaySpecsTest {
    @Test
    fun promptsAreJoinedAndSortedAsWindowDoes() {
        val arranged = HelpSpec.arrange(
            listOf(
                HelpPrompt("up/down", "choose"),
                HelpPrompt("left/right", "choose"),
                HelpPrompt("a", "select"),
                HelpPrompt("a", "again"),
                HelpPrompt("start", "menu"),
                HelpPrompt("back", "options"),
                HelpPrompt("lr", "system"),
            ),
        )
        // ES-DE's join only takes up/down with a label first seen on another button than left/right (and the other way
        // round), so these two stay apart.
        assertEquals(listOf("back", "start", "a", "left/right", "up/down", "lr"), arranged.map { it.button })
        val joined = HelpSpec.arrange(listOf(HelpPrompt("x", "go"), HelpPrompt("up/down", "go")))
        assertEquals(listOf("up/down/left/right"), joined.map { it.button })
    }

    @Test
    fun helpDefaults() {
        val spec = HelpSpec.from(null, 1920f, 1080f)
        assertEquals(1920f * 0.012f, spec.pos.x, 0.01f)
        assertEquals(1080f * 0.9515f, spec.pos.y, 0.01f)
        assertEquals(0.035f * 1080f, spec.fontSize, 0.01f)
        assertEquals(0x777777FFL, spec.textColor)
        assertEquals(LetterCase.UPPERCASE, spec.letterCase)
        assertTrue(spec.shows("x"))
        assertEquals(ComponentScope.SHARED, spec.scope)
        // Vertical screens: 0.025 of the width, lower position.
        val vertical = HelpSpec.from(null, 1080f, 1920f)
        assertEquals(0.025f * 1080f, vertical.fontSize, 0.01f)
        assertEquals(1920f * 0.975f, vertical.pos.y, 0.01f)
    }

    @Test
    fun helpThemeProperties() {
        val element = ThemeElement("helpsystem")
        element.properties["entries"] = "a, b\tstart"
        element.properties["entryRelativeScale"] = 0.5f
        element.properties["fontSize"] = 0.05f
        element.properties["scope"] = "view"
        element.properties["button_button_a_XBOX"] = "/theme/a.svg"
        val spec = HelpSpec.from(element, 1920f, 1080f)
        assertTrue(spec.shows("a"))
        assertFalse(spec.shows("up/down"))
        assertEquals(54f, spec.fontSize, 0.01f)
        assertEquals(27f, spec.textFontSize, 0.01f)
        assertEquals(1f, spec.iconScale, 0f)
        assertEquals(ComponentScope.VIEW, spec.scope)
        assertEquals("/theme/a.svg", spec.iconPath("a", File("/b")))
        assertEquals(File(File("/b", "help"), "button_b_XBOX.svg").path, spec.iconPath("b", File("/b")))
    }

    @Test
    fun statusAndClock() {
        val status = StatusSpec.from(null, 1920f, 1080f)
        assertEquals(38f, status.height, 0f)
        assertEquals(Vec2(1f, 0f), status.origin)
        assertEquals(StatusSpec.allowedEntries, status.entries)
        assertEquals("battery_low", StatusSpec.batteryIcon(25, false))
        assertEquals("battery_medium", StatusSpec.batteryIcon(26, false))
        assertEquals("battery_full", StatusSpec.batteryIcon(95, false))
        assertEquals("battery_charging", StatusSpec.batteryIcon(10, true))
        val element = ThemeElement("systemstatus")
        element.properties["entries"] = "battery wifi"
        element.properties["icon_icon_wifi"] = "/t/wifi.svg"
        val themed = StatusSpec.from(element, 1920f, 1080f)
        assertEquals(listOf("wifi", "battery"), themed.entries)
        assertEquals("/t/wifi.svg", themed.iconPath("wifi", File("/b")))

        val clock = ClockSpec.from(null, 1920f, 1080f)
        assertEquals("%H:%M", clock.format)
        assertEquals(0xFFFFFFFFL, clock.color)
        assertFalse(clock.background.visible)
    }

    @Test
    fun viewDefaultsWhenMissing() {
        val overlays = ViewOverlays.from(ThemeData.Empty, "system", 1920f, 1080f)
        assertEquals(1, overlays.help.size)
        assertEquals(1, overlays.clocks.size)
        assertEquals(1, overlays.statuses.size)
    }
}
