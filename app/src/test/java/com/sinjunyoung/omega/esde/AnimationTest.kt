package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.util.zip.CRC32

class AnimationTest {
    // Expected frames: CRC32 of each frame as big-endian ARGB (fully transparent = 0), composited by Pillow 13.
    private val expected = mapOf(
        "disposals.gif" to longArrayOf(0x42d716adL, 0xbd5f31fcL, 0x0fa88120L, 0x63adea00L, 0xded397a8L, 0xb2ef940bL),
        "moving.gif" to longArrayOf(0xb332c98cL, 0xafbd3d23L, 0x1aefcd3aL, 0x057df4deL, 0x08c6e914L, 0xc3d801b3L, 0x0a9366b6L, 0x481812ecL),
        "interlaced.gif" to longArrayOf(0xb862f8ddL),
    )

    private fun gif(name: String): GifFile {
        val bytes = javaClass.getResourceAsStream("/esde/$name")!!.use { it.readBytes() }
        return GifFile.parse(bytes)!!
    }

    private fun crc(pixels: IntArray): Long {
        val buffer = ByteBuffer.allocate(pixels.size * 4)
        pixels.forEach { buffer.putInt(if (it ushr 24 == 0) 0 else it) }
        return CRC32().apply { update(buffer.array()) }.value
    }

    @Test
    fun framesMatchReferenceCompositing() {
        for ((name, crcs) in expected) {
            val gif = gif(name)
            assertEquals(name, crcs.size, gif.frameCount)
            val compositor = gif.compositor()
            // Forward, then backward: going back starts over from the first frame.
            val order = crcs.indices.toList() + crcs.indices.reversed()
            for (index in order) {
                assertEquals("$name frame $index", crcs[index], crc(compositor.frame(index)))
            }
        }
    }

    @Test
    fun disposalsAndDelaysAreRead() {
        val gif = gif("disposals.gif")
        assertEquals(listOf(1, 2, 3, 1, 2, 0), gif.frames.map { it.disposal })
        assertEquals(40, gif.firstFrameTime)
        assertTrue(gif("interlaced.gif").frames.single().interlaced)
    }

    @Test
    fun notAGif() {
        assertNull(GifFile.parse("GIF89a".toByteArray()))
        assertNull(GifFile.parse(ByteArray(64)))
    }

    @Test
    fun truncatedFileKeepsWhatDecodes() {
        val bytes = javaClass.getResourceAsStream("/esde/moving.gif")!!.use { it.readBytes() }
        val gif = GifFile.parse(bytes.copyOf(bytes.size / 2))!!
        assertTrue(gif.frameCount in 1..7)
        gif.compositor().frame(gif.frameCount - 1)
    }

    @Test
    fun gifFrameTimeFallsBackOutsideEsdeRange() {
        assertEquals(40.0, AnimationClock.gifFrameTime(40), 0.0)
        assertEquals(100.0, AnimationClock.gifFrameTime(0), 0.0)
        assertEquals(100.0, AnimationClock.gifFrameTime(10), 0.0)
        assertEquals(100.0, AnimationClock.gifFrameTime(1010), 0.0)
    }

    /** Runs [ms] of 10 ms updates and renders, returning the frames presented. */
    private fun AnimationClock.run(ms: Int): List<Int> {
        val shown = ArrayList<Int>()
        repeat(ms / 10) {
            update(10)
            render { shown += it; true }
        }
        return shown
    }

    @Test
    fun normalLoopsAtFramePace() {
        val clock = AnimationClock(4, 40.0, 1f, startReverse = false, alternate = false, iterationCount = 0)
        assertEquals(40, clock.targetPacing)
        // Wrapping at the end of a pass resets the time, which costs one update.
        assertEquals(listOf(0, 1, 2, 3, 0, 1), clock.run(250))
    }

    @Test
    fun speedScalesPacing() {
        assertEquals(20, AnimationClock(4, 40.0, 2f, false, false, 0).targetPacing)
        // Speed clamps to 0.2; 40 / 0.2f is just under 200, cut to an int as ES-DE does.
        assertEquals(199, AnimationClock(4, 40.0, 0.1f, false, false, 0).targetPacing)
    }

    @Test
    fun reverseAndAlternate() {
        assertEquals(listOf(3, 2, 1, 0, 3), AnimationClock(4, 40.0, 1f, true, false, 0).run(210))
        assertEquals(listOf(0, 1, 2, 3, 2, 1, 0, 1), AnimationClock(4, 40.0, 1f, false, true, 0).run(340))
        assertEquals(listOf(3, 2, 1, 0, 1, 2), AnimationClock(4, 40.0, 1f, true, true, 0).run(250))
    }

    @Test
    fun iterationsStopOnLastShownFrame() {
        val clock = AnimationClock(3, 40.0, 1f, false, false, 2)
        assertEquals(listOf(0, 1, 2, 0, 1, 2), clock.run(600))
        assertTrue(clock.paused)
        clock.reset()
        assertFalse(clock.paused)
        assertEquals(listOf(0, 1), clock.run(80))
        // Alternating: a pass back counts, so 1 iteration is there and back.
        assertEquals(listOf(0, 1, 2, 1, 0), AnimationClock(3, 40.0, 1f, false, true, 1).run(600))
    }

    @Test
    fun slowFrameIsNotSkippedWhileUntaken() {
        val clock = AnimationClock(4, 40.0, 1f, false, false, 0)
        val shown = ArrayList<Int>()
        var ready = false
        repeat(12) { tick ->
            clock.update(10)
            clock.render { frame -> (ready || frame == 0).also { if (it) shown += frame } }
            if (tick == 8) ready = true
        }
        assertEquals(listOf(0, 1), shown)
    }

    @Test
    fun pausedHoldsFrame() {
        val clock = AnimationClock(4, 40.0, 1f, false, false, 0)
        clock.run(80)
        clock.pause()
        assertEquals(emptyList<Int>(), clock.run(200))
    }

    private fun spec(vararg props: Pair<String, Any>): AnimationSpec {
        val file = java.io.File.createTempFile("anim", ".gif").apply { deleteOnExit() }
        val element = ThemeElement("animation")
        element.properties["path"] = file.path
        props.forEach { (name, value) -> element.properties[name] = value }
        return AnimationSpec.from(element, 1920f, 1080f)!!
    }

    @Test
    fun sizing() {
        // Default: 20 % of the screen, stretched.
        assertEquals(Vec2(384f, 216f), spec().size(100, 50))
        assertEquals(576f, spec().pos.x, 0.01f)
        assertEquals(324f, spec().pos.y, 0.01f)
        // One axis 0: the file's aspect ratio.
        assertEquals(Vec2(192f, 96f), spec("size" to Vec2(0.1f, 0f)).size(100, 50))
        assertEquals(Vec2(216f, 108f), spec("size" to Vec2(0f, 0.1f)).size(200, 100))
        // maxSize: fits inside, keeping the ratio.
        assertEquals(Vec2(384f, 192f), spec("maxSize" to Vec2(0.2f, 0.5f)).size(100, 50))
        assertEquals(Vec2(108f, 216f), spec("maxSize" to Vec2(0.5f, 0.2f)).size(50, 100))
        // 0 0 is clamped to 0.01 0.01; values over 1 are clamped.
        assertEquals(Vec2(19f, 10f), spec("size" to Vec2(0f, 0f)).size(100, 50))
        assertEquals(Vec2(1920f, 1080f), spec("size" to Vec2(3f, 2f)).size(100, 50))
    }

    @Test
    fun properties() {
        val s = spec("direction" to "alternateReverse", "iterationCount" to 12L, "speed" to 5f, "rotation" to 45f, "scaleFactor" to 0.05f)
        assertTrue(s.startReverse)
        assertTrue(s.alternate)
        assertEquals(10, s.iterationCount)
        assertEquals(3f, s.speed, 0f)
        assertTrue(s.linear)
        assertEquals(0.1f, s.scaleFactor, 0f)
        assertEquals(35f, s.zIndex, 0f)
        assertFalse(spec("rotation" to 90f).linear)
        assertFalse(spec("rotation" to 45f, "interpolation" to "nearest").linear)
    }

    @Test
    fun skippedElements() {
        val element = ThemeElement("animation")
        assertNull(AnimationSpec.from(element, 1920f, 1080f))
        val file = java.io.File.createTempFile("anim", ".png").apply { deleteOnExit() }
        element.properties["path"] = file.path
        assertNull(AnimationSpec.from(element, 1920f, 1080f))
        element.properties["path"] = file.path.removeSuffix(".png") + "-missing.gif"
        assertNull(AnimationSpec.from(element, 1920f, 1080f))
    }
}
