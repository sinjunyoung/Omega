package com.sinjunyoung.omega.esde

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class WavGainTest {
    private fun wav16(samples: ShortArray, format: Int = 1, bits: Int = 16): ByteArray {
        val data = ByteArray(samples.size * 2)
        samples.forEachIndexed { i, s -> data[i * 2] = s.toByte(); data[i * 2 + 1] = (s.toInt() shr 8).toByte() }
        fun le(v: Int, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }
        return "RIFF".toByteArray() + le(36 + data.size, 4) + "WAVE".toByteArray() +
            "fmt ".toByteArray() + le(16, 4) + le(format, 2) + le(1, 2) + le(32000, 4) + le(64000, 4) + le(2, 2) + le(bits, 2) +
            "data".toByteArray() + le(data.size, 4) + data
    }

    private fun samples(wav: ByteArray): ShortArray = ShortArray((wav.size - 44) / 2) { i -> ((wav[44 + i * 2].toInt() and 0xFF) or (wav[45 + i * 2].toInt() shl 8)).toShort() }

    @Test
    fun quietSamplesScaleLinearly() {
        val out = WavGain.amplify(wav16(shortArrayOf(1000, -1000, 0, 4000)), 2f)!!
        assertArrayEquals(shortArrayOf(2000, -2000, 0, 8000), samples(out))
    }

    @Test
    fun loudSamplesBendInsteadOfClipping() {
        val out = samples(WavGain.amplify(wav16(shortArrayOf(20000, 30000, -32768)), 1.5f)!!)
        assertTrue(out.all { abs(it.toInt()) <= 32767 })
        assertTrue(out[0] < out[1])
        assertTrue(out[2] < 0)
    }

    @Test
    fun headerIsKept() {
        val source = wav16(shortArrayOf(100, 200))
        val out = WavGain.amplify(source, 3f)!!
        assertEquals(source.size, out.size)
        assertArrayEquals(source.copyOfRange(0, 44), out.copyOfRange(0, 44))
    }

    @Test
    fun otherFormatsAreLeftAlone() {
        assertNull(WavGain.amplify(wav16(shortArrayOf(1), format = 3), 2f))
        assertNull(WavGain.amplify(wav16(shortArrayOf(1), bits = 24), 2f))
        assertNull(WavGain.amplify("OggS".toByteArray(), 2f))
    }

    @Test
    fun shapeIsContinuousAtTheKnee() {
        assertEquals(0.8f, WavGain.shape(0.8f), 1e-6f)
        assertEquals(0.8f, WavGain.shape(0.8001f), 1e-3f)
        assertTrue(WavGain.shape(10f) <= 1f)
        assertTrue(WavGain.shape(1.2f) < WavGain.shape(1.5f))
    }

    @Test
    fun bundledSoundsAmplify() {
        val directory = listOf(File("src/main/assets/esde/sounds"), File("app/src/main/assets/esde/sounds")).firstOrNull { it.isDirectory } ?: return
        for (file in directory.listFiles()!!.filter { it.extension == "wav" }) {
            val out = WavGain.amplify(file.readBytes(), 2f)
            assertTrue(file.name, out != null && out.size == file.length().toInt())
            assertEquals(file.name, file.inputStream().use { WavInfo.durationMs(it) }, out!!.inputStream().use { WavInfo.durationMs(it) })
        }
    }
}
