package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselLayoutTest {
    private fun element(vararg properties: Pair<String, Any>): ThemeElement =
        ThemeElement("carousel").apply { properties.forEach { (key, value) -> this.properties[key] = value } }

    @Test
    fun centersSelectedItemOfHorizontalCarousel() {
        val config = CarouselConfig.from(
            element(
                "pos" to Vec2(0.5f, 0.5f), "size" to Vec2(1f, 1f), "origin" to Vec2(0.5f, 0.5f),
                "itemSize" to Vec2(0.115f, 0.25f), "itemScale" to 3f, "maxItemCount" to 9.2f,
                "selectedItemMargins" to Vec2(0.12f, 0.12f), "unfocusedItemOpacity" to 1f,
            ),
            1920f, 1080f,
        )
        val items = CarouselLayout.items(config, 0f, 10, false)
        val selected = items.last()
        assertEquals(0, selected.index)
        assertEquals(1f, selected.scale, 0.0001f)
        assertEquals(960f, selected.transform.tx + config.itemSize.x / 2f, 0.01f)
        assertEquals(405f, selected.transform.ty, 0.01f)
        val next = items.first { it.index == 1 }
        assertEquals(1f / 3f, next.scale, 0.0001f)
        assertEquals(1288.7f, next.transform.tx, 0.1f)
    }

    @Test
    fun wheelRotatesItemsAroundOrigin() {
        val config = CarouselConfig.from(element("type" to "verticalWheel", "itemRotation" to 10f), 1000f, 1000f)
        val items = CarouselLayout.items(config, 0f, 5, false)
        val center = items.last()
        assertEquals(0f, center.distance, 0f)
        val above = items.first { it.distance == -1f }
        val below = items.first { it.distance == 1f }
        assertEquals(-above.transform.b, below.transform.b, 0.0001f)
        assertTrue(below.transform.b > 0f)
    }

    @Test
    fun picksShortestPathAndWraps() {
        assertEquals(-1f, CarouselLayout.shortestTarget(0f, 9, 10, -1, 0), 0f)
        assertEquals(10f, CarouselLayout.shortestTarget(9f, 0, 10, 1, 0), 0f)
        assertEquals(9.5f, CarouselLayout.wrap(-0.5f, 10), 0f)
        assertEquals(400, CarouselLayout.animationTime(0f, 1f, 1))
        assertEquals(300, CarouselLayout.animationTime(0.5f, 1f, 1))
    }

    @Test
    fun hitTestingUsesInverseTransform() {
        val transform = Affine.Identity.translate(100f, 50f).scale(2f)
        assertTrue(transform.contains(10f, 10f, 115f, 65f))
        assertTrue(!transform.contains(10f, 10f, 125f, 65f))
        assertNotNull(transform.invert())
    }

    @Test
    fun repeatsWithScrollTiers() {
        val repeater = ScrollRepeater(ScrollRepeater.Slow)
        repeater.start(1)
        assertEquals(0, repeater.update(499, 10))
        assertEquals(1, repeater.update(1, 10))
        assertEquals(1, repeater.tier)
        assertEquals(1, repeater.update(200, 10))
        assertEquals(2, repeater.update(400, 10))
        repeater.stop()
        assertEquals(0, repeater.update(1000, 10))
    }

    @Test
    fun sizesImagesLikeImageComponent() {
        val max = ImageSizing.frame(Vec2(400f, 200f), Vec2(100f, 100f), SizeMode.MAX, Vec2(0.5f, 0.5f), 1920f, 1080f)
        assertEquals(Vec2(100f, 50f), max.size)
        val resize = ImageSizing.frame(Vec2(400f, 200f), Vec2(0f, 100f), SizeMode.RESIZE, Vec2(0.5f, 0.5f), 1920f, 1080f)
        assertEquals(Vec2(200f, 100f), resize.size)
        val crop = ImageSizing.frame(Vec2(400f, 200f), Vec2(100f, 100f), SizeMode.CROP, Vec2(0.5f, 0.5f), 1920f, 1080f)
        assertEquals(100f, crop.size.x, 0.01f)
        assertEquals(100f, crop.size.y, 0.01f)
        assertEquals(0.25f, crop.cropLeft, 0.001f)
        assertEquals(0.25f, crop.cropRight, 0.001f)
        val left = ImageSizing.frame(Vec2(400f, 200f), Vec2(100f, 100f), SizeMode.CROP, Vec2(0f, 0.5f), 1920f, 1080f)
        assertEquals(0f, left.cropLeft, 0.001f)
        assertEquals(0.5f, left.cropRight, 0.001f)
    }
}
