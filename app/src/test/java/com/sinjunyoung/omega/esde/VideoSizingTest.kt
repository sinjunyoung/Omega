package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSizingTest {
    private fun video(vararg properties: Pair<String, Any>): ThemeElement = ThemeElement("video").apply { properties.forEach { this.properties[it.first] = it.second } }

    private fun assertVec(expected: Vec2, actual: Vec2?) {
        assertEquals(expected.x, actual!!.x, 0.01f)
        assertEquals(expected.y, actual.y, 0.01f)
    }

    @Test
    fun cropFillsTheAreaAndCutsTheLongSide() {
        val spec = VideoSpec.from(video("pos" to Vec2(0f, 0f), "cropSize" to Vec2(1f, 1f)), 1920f, 1080f)
        val layout = VideoSizing.layout(spec, 640, 480)!!
        assertVec(Vec2(1920f, 1080f), layout.size)
        assertEquals(0f, layout.u0, 1e-4f)
        assertEquals(1f, layout.u1, 1e-4f)
        assertEquals(0.125f, layout.v0, 1e-4f)
        assertEquals(0.875f, layout.v1, 1e-4f)
        // pos 0 0: no black frame, as in calculateBlackFrame.
        assertNull(layout.blackFrameSize)
    }

    @Test
    fun cropPosMovesTheShownPart() {
        val spec = VideoSpec.from(video("cropSize" to Vec2(1f, 1f), "cropPos" to Vec2(0.5f, 0f)), 1920f, 1080f)
        val layout = VideoSizing.layout(spec, 640, 480)!!
        assertEquals(0f, layout.v0, 1e-4f)
        assertEquals(0.75f, layout.v1, 1e-4f)
    }

    @Test
    fun maxSizeKeepsTheAspectRatio() {
        val spec = VideoSpec.from(video("maxSize" to Vec2(1f, 1f)), 1920f, 1080f)
        assertVec(Vec2(1440f, 1080f), VideoSizing.layout(spec, 640, 480)!!.size)
    }

    @Test
    fun oneSizeComponentKeepsTheAspectRatio() {
        val spec = VideoSpec.from(video("size" to Vec2(0f, 0.5f)), 1000f, 1000f)
        assertVec(Vec2(666.67f, 500f), VideoSizing.layout(spec, 640, 480)!!.size)
        val natural = VideoSpec.from(video(), 1000f, 1000f)
        assertVec(Vec2(640f, 480f), VideoSizing.layout(natural, 640, 480)!!.size)
    }

    @Test
    fun pillarboxesFillTheAreaBelowTheThreshold() {
        val spec = VideoSpec.from(video("pos" to Vec2(0.1f, 0.1f), "maxSize" to Vec2(0.5f, 0.5f), "origin" to Vec2(0.5f, 0.5f)), 1000f, 1000f)
        val layout = VideoSizing.layout(spec, 640, 480)!!
        assertVec(Vec2(500f, 375f), layout.size)
        assertVec(Vec2(0f, -62.5f), layout.blackFramePos)
        assertVec(Vec2(500f, 500f), layout.blackFrameSize)
    }

    @Test
    fun originOtherThanCentreOffsetsTheVideo() {
        val spec = VideoSpec.from(video("pos" to Vec2(0.1f, 0.1f), "maxSize" to Vec2(0.5f, 0.5f)), 1000f, 1000f)
        val layout = VideoSizing.layout(spec, 640, 480)!!
        // Origin 0 0: the 125 px of pillarbox height go below the video instead of around it.
        assertVec(Vec2(0f, 62.5f), layout.videoOffset)
        assertVec(Vec2(0f, 0f), layout.blackFramePos)
    }

    @Test
    fun withoutPillarboxesTheFrameMatchesTheVideo() {
        val spec = VideoSpec.from(video("pos" to Vec2(0.1f, 0.1f), "maxSize" to Vec2(0.5f, 0.5f), "pillarboxes" to false), 1000f, 1000f)
        val layout = VideoSizing.layout(spec, 640, 480)!!
        assertVec(Vec2(0f, 0f), layout.blackFramePos)
        assertVec(layout.size, layout.blackFrameSize)
    }

    @Test
    fun delayOnlyWithImageTypes() {
        assertEquals(0, VideoSpec.from(video("delay" to 3f), 1000f, 1000f).startDelay)
        assertEquals(1500, VideoSpec.from(video("imageType" to "screenshot"), 1000f, 1000f).startDelay)
        assertEquals(3000, VideoSpec.from(video("imageType" to "screenshot", "delay" to 3f), 1000f, 1000f).startDelay)
        assertEquals(15000, VideoSpec.from(video("imageType" to "cover", "delay" to 40f), 1000f, 1000f).startDelay)
        // A duplicate type empties the list, and with it the delay.
        assertEquals(0, VideoSpec.from(video("imageType" to "cover,cover"), 1000f, 1000f).startDelay)
    }

    @Test
    fun defaults() {
        val spec = VideoSpec.from(video(), 1000f, 1000f)
        assertTrue(spec.audio)
        assertTrue(spec.blackFrame)
        assertTrue(spec.pillarboxes)
        assertEquals(1000f, spec.fadeInTime, 0f)
        assertEquals(30f, spec.zIndex, 0f)
        assertEquals(0, spec.iterationCount)
        assertFalse(spec.imageWhenDone)
        val custom = VideoSpec.from(
            video("audio" to false, "fadeInType" to "transparent", "fadeInTime" to 1.5f, "iterationCount" to 20L, "onIterationsDone" to "image", "videoCornerRadius" to 0.01f),
            1000f,
            1000f,
        )
        assertFalse(custom.audio)
        assertFalse(custom.blackFrame)
        assertEquals(1500f, custom.fadeInTime, 0f)
        assertEquals(10, custom.iterationCount)
        assertTrue(custom.imageWhenDone)
        assertEquals(10f, custom.cornerRadius, 1e-4f)
    }

    @Test
    fun missingStaticFileIsRemembered() {
        val spec = VideoSpec.from(video("path" to "/nonexistent/video.mp4"), 1000f, 1000f)
        assertNull(spec.staticPath)
        assertTrue(spec.staticMissing)
    }
}
