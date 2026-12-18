package com.sinjunyoung.omega.esde

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ThemeLoaderTest {
    private lateinit var root: File
    private lateinit var theme: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("omega-esde").toFile()
        theme = File(root, "test-es-de").apply { mkdirs() }
        file(
            "capabilities.xml",
            """
            <themeCapabilities>
                <themeName>Test</themeName>
                <aspectRatio>4:3</aspectRatio>
                <aspectRatio>16:9</aspectRatio>
                <aspectRatio>21:9</aspectRatio>
                <fontSize>large</fontSize>
                <fontSize>medium</fontSize>
                <language>ko_KR</language>
                <language>en_US</language>
                <variant name="all"><label>All</label></variant>
                <variant name="carousel"><label language="ko_KR">캐러셀</label><label>Carousel</label></variant>
                <variant name="list"><selectable>false</selectable></variant>
                <colorScheme name="dark"/>
                <colorScheme name="light"/>
                <transitions name="slidey">
                    <systemToSystem>slide</systemToSystem>
                    <gamelistToGamelist>fade</gamelistToGamelist>
                </transitions>
            </themeCapabilities>
            """,
        )
        file("assets/logo.png", "png")
        file(
            "theme.xml",
            """
            <theme>
                <include>./colors.xml</include>
                <include>./system/${'$'}{system.theme}.xml</include>
                <variables>
                    <logo>./assets/logo.png</logo>
                </variables>
                <language name="ko_KR">
                    <variables><label>한국어</label></variables>
                </language>
                <language name="en_US">
                    <variables><label>English</label></variables>
                </language>
                <aspectRatio name="16:9">
                    <view name="system"><carousel name="systems"><size>1 0.5</size></carousel></view>
                </aspectRatio>
                <aspectRatio name="21:9">
                    <view name="system"><carousel name="systems"><size>1 0.4</size></carousel></view>
                </aspectRatio>
                <variant name="all">
                    <view name="system, gamelist">
                        <image name="background, overlay">
                            <path>${'$'}{logo}</path>
                            <color>${'$'}{textColor}</color>
                            <zIndex>0</zIndex>
                        </image>
                    </view>
                </variant>
                <variant name="carousel">
                    <view name="system">
                        <carousel name="systems">
                            <type>horizontal</type>
                        </carousel>
                        <text name="label">
                            <text>${'$'}{label} ${'$'}{system.name.noCollections}</text>
                            <systemdata>${'$'}{system.name.autoCollections}</systemdata>
                        </text>
                    </view>
                </variant>
                <variant name="list">
                    <view name="system">
                        <textlist name="systems"/>
                    </view>
                </variant>
            </theme>
            """,
        )
        file(
            "colors.xml",
            """
            <theme>
                <variables><textColor>FF0000</textColor></variables>
                <colorScheme name="dark"><variables><textColor>112233</textColor></variables></colorScheme>
                <colorScheme name="light"><variables><textColor>EEEEEEAA</textColor></variables></colorScheme>
            </theme>
            """,
        )
        file("system/snes.xml", "<theme><view name=\"system\"><image name=\"background\"><zIndex>5</zIndex><opacity>0.5</opacity></image></view></theme>")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(path: String, text: String): File =
        File(theme, path).apply {
            parentFile?.mkdirs()
            writeText(text.trimIndent())
        }

    private fun load(choices: ThemeChoices = ThemeChoices(), ratio: Float = 1.7777f, locale: String = "ko_KR", system: String = "snes"): ThemeData {
        val entry = ThemeCatalog.find(root, "test-es-de")!!
        val selection = ThemeSelection.resolve(entry.capabilities, choices, ratio, locale)
        return ThemeLoader(entry.capabilities, selection, root).load(entry.themeFile(system)!!, SystemVariables.build(system, "Super Famicom", system, SystemKind.GAMES))
    }

    @Test
    fun readsCapabilitiesInSpecOrder() {
        val capabilities = ThemeCapabilitiesReader.read(theme)
        assertEquals("Test", capabilities.themeName)
        assertEquals(listOf("carousel", "list"), capabilities.variants.map { it.name })
        assertFalse(capabilities.variants.first { it.name == "list" }.selectable)
        assertEquals(listOf("en_US" to "Carousel", "ko_KR" to "캐러셀"), capabilities.variants.first().labels)
        assertEquals(listOf("medium", "large"), capabilities.fontSizes)
        assertEquals(listOf("automatic", "16:9", "4:3", "21:9"), capabilities.aspectRatios)
        assertEquals(listOf("automatic", "en_US", "ko_KR"), capabilities.languages)
        assertEquals(listOf("dark", "light"), capabilities.colorSchemes.map { it.name })
        val transition = capabilities.transitions.single()
        assertEquals(TransitionAnimation.SLIDE, transition.animations["systemToSystem"])
        assertEquals(TransitionAnimation.SLIDE, transition.animations["startupToSystem"])
        assertEquals(TransitionAnimation.FADE, transition.animations["startupToGamelist"])
    }

    @Test
    fun skipsThemesWithoutCapabilitiesAndDisabledFolders() {
        File(root, "plain").mkdirs()
        File(root, "old-disabled").mkdirs()
        File(root, "old-disabled/capabilities.xml").writeText("<themeCapabilities/>")
        assertEquals(listOf("test-es-de"), ThemeCatalog.scan(root).map { it.id })
    }

    @Test
    fun appliesIncludesVariablesAndSelectedVariant() {
        val data = load()
        val background = data.element("system", "image_background", "image")!!
        assertEquals(File(theme, "assets/logo.png").path, background.path("path"))
        assertEquals(0x112233FFL, background.color("color"))
        assertEquals(0f, background.float("zIndex"))
        assertEquals(0.5f, background.float("opacity"))
        assertTrue(data.element("gamelist", "image_overlay") != null)
        assertTrue(data.element("system", "carousel_systems", "carousel") != null)
        assertNull(data.element("system", "textlist_systems"))
    }

    @Test
    fun colorSchemeOverridesIncludedVariables() {
        val data = load(ThemeChoices(colorScheme = "light"))
        assertEquals(0xEEEEEEAAL, data.element("system", "image_background")!!.color("color"))
    }

    @Test
    fun picksClosestAspectRatioAutomatically() {
        val wide = load(ratio = 2.22f)
        assertEquals(Vec2(1f, 0.4f), wide.element("system", "carousel_systems")!!.pair("size"))
        val normal = load(ratio = 1.78f)
        assertEquals(Vec2(1f, 0.5f), normal.element("system", "carousel_systems")!!.pair("size"))
    }

    @Test
    fun resolvesLanguageAndSkipsInapplicableSystemVariables() {
        val korean = load(locale = "ko_KR").element("system", "text_label")!!
        assertEquals("한국어 snes", korean.string("text"))
        assertFalse(korean.has("systemdata"))
        val fallback = load(locale = "ja_JP").element("system", "text_label")!!
        assertEquals("English snes", fallback.string("text"))
    }

    @Test
    fun fallsBackToRootThemeFileWithoutSystemFolder() {
        val entry = ThemeCatalog.find(root, "test-es-de")!!
        assertEquals(File(theme, "theme.xml"), entry.themeFile("megadrive"))
        val data = load(system = "megadrive")
        assertFalse(data.element("system", "image_background")!!.has("opacity"))
    }

    @Test(expected = ThemeException::class)
    fun rejectsUnknownProperty() {
        file("system/snes.xml", "<theme><view name=\"system\"><image name=\"x\"><bogus>1</bogus></image></view></theme>")
        load()
    }

    @Test(expected = ThemeException::class)
    fun rejectsMissingExplicitInclude() {
        file("colors.xml", "<theme><include>./missing.xml</include></theme>")
        load()
    }

    @Test
    fun parsesNumbersLikeTheCLibrary() {
        assertEquals(0.5f, ThemeLoader.atof(" 0.5abc"))
        assertEquals(0f, ThemeLoader.atof("abc"))
        assertEquals(16L, ThemeLoader.strtoul("0x10"))
        assertEquals(42L, ThemeLoader.strtoul("42"))
    }
}
