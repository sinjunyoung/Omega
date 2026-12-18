package com.sinjunyoung.omega.esde

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ThemeDataCacheTest {
    private lateinit var root: File
    private lateinit var theme: File
    private lateinit var cache: File

    @Before
    fun setUp() {
        root = Files.createTempDirectory("omega-cache").toFile()
        theme = File(root, "theme").apply { mkdirs() }
        cache = File(root, "cache.bin")
        write("capabilities.xml", "<themeCapabilities><themeName>T</themeName><aspectRatio>16:9</aspectRatio></themeCapabilities>")
        write(
            "theme.xml",
            """
            <theme>
                <include>./base.xml</include>
                <include>./system/${'$'}{system.theme}.xml</include>
                <view name="system">
                    <image name="logo"><pos>0.1 0.2</pos><color>ff0000</color><tile>true</tile></image>
                    <text name="title"><text>${'$'}{system.fullName}</text><fontSize>0.05</fontSize></text>
                </view>
            </theme>
            """,
        )
        write("base.xml", "<theme><variables><accent>00ff00</accent></variables><view name=\"all\"><sound name=\"select\"><path>./select.wav</path></sound></view></theme>")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun write(name: String, text: String) {
        File(theme, name).apply { parentFile.mkdirs() }.writeText(text.trimIndent())
    }

    private fun load(): Pair<ThemeData, Set<File>> {
        val capabilities = ThemeCapabilitiesReader.read(theme)
        val selection = ThemeSelection.resolve(capabilities, ThemeChoices(), 16f / 9f, "en_US")
        val loader = ThemeLoader(capabilities, selection, root)
        val data = loader.load(File(theme, "theme.xml"), SystemVariables.build("snes", "Super Nintendo", "snes", SystemKind.GAMES))
        return data to loader.dependencies.toSet()
    }

    private fun assertSame(expected: ThemeData, actual: ThemeData) {
        assertEquals(expected.variables, actual.variables)
        assertEquals(expected.variantTransitions, actual.variantTransitions)
        assertEquals(expected.views.keys.toList(), actual.views.keys.toList())
        for ((name, view) in expected.views) {
            val other = actual.views.getValue(name)
            assertEquals(view.elements.keys.toList(), other.elements.keys.toList())
            for ((key, element) in view.elements) {
                assertEquals(element.type, other.elements.getValue(key).type)
                assertEquals(element.properties, other.elements.getValue(key).properties)
            }
        }
    }

    @Test
    fun roundTrip() {
        val (data, dependencies) = load()
        ThemeDataCache.write(cache, "key", data, dependencies)
        val read = ThemeDataCache.read(cache, "key") { ThemeDataCache.stampOf(File(it)) }
        assertNotNull(read)
        assertSame(data, read!!)
    }

    @Test
    fun otherKeyMisses() {
        val (data, dependencies) = load()
        ThemeDataCache.write(cache, "key", data, dependencies)
        assertNull(ThemeDataCache.read(cache, "other") { ThemeDataCache.stampOf(File(it)) })
    }

    @Test
    fun changedIncludeMisses() {
        val (data, dependencies) = load()
        ThemeDataCache.write(cache, "key", data, dependencies)
        val base = File(theme, "base.xml")
        base.appendText(" ")
        base.setLastModified(base.lastModified() + 5000)
        assertNull(ThemeDataCache.read(cache, "key") { ThemeDataCache.stampOf(File(it)) })
    }

    @Test
    fun missingIncludeThatAppearsMisses() {
        val (data, dependencies) = load()
        ThemeDataCache.write(cache, "key", data, dependencies)
        assertNotNull(ThemeDataCache.read(cache, "key") { ThemeDataCache.stampOf(File(it)) })
        write("system/snes.xml", "<theme><view name=\"system\"><text name=\"extra\"><text>x</text></text></view></theme>")
        assertNull(ThemeDataCache.read(cache, "key") { ThemeDataCache.stampOf(File(it)) })
    }

    @Test
    fun brokenFileMisses() {
        cache.writeText("not a cache")
        assertNull(ThemeDataCache.read(cache, "key") { ThemeDataCache.stampOf(File(it)) })
    }
}
