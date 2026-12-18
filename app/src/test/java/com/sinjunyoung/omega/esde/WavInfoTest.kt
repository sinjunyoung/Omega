package com.sinjunyoung.omega.esde

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class WavInfoTest {
    private fun wav(byteRate: Int, dataSize: Int, extra: ByteArray? = null): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(value: Int) = out.write(byteArrayOf(value.toByte(), (value shr 8).toByte(), (value shr 16).toByte(), (value shr 24).toByte()))
        fun short(value: Int) = out.write(byteArrayOf(value.toByte(), (value shr 8).toByte()))
        out.write("RIFF".toByteArray())
        int(0)
        out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray())
        int(16)
        short(1)
        short(2)
        int(44100)
        int(byteRate)
        short(4)
        short(16)
        if (extra != null) {
            out.write("LIST".toByteArray())
            int(extra.size)
            out.write(extra)
            if (extra.size % 2 == 1) out.write(0)
        }
        out.write("data".toByteArray())
        int(dataSize)
        return out.toByteArray()
    }

    @Test
    fun durationFromDataAndByteRate() {
        assertEquals(500L, WavInfo.durationMs(wav(176400, 88200).inputStream()))
    }

    @Test
    fun skipsOtherChunksIncludingOddPadding() {
        assertEquals(1000L, WavInfo.durationMs(wav(176400, 176400, ByteArray(3)).inputStream()))
    }

    @Test
    fun notAWave() {
        assertNull(WavInfo.durationMs("OggS0000".toByteArray().inputStream()))
        assertNull(WavInfo.durationMs(ByteArray(0).inputStream()))
    }

    @Test
    fun bundledEsdeSounds() {
        val directory = listOf(File("src/main/assets/esde/sounds"), File("app/src/main/assets/esde/sounds")).firstOrNull { it.isDirectory } ?: return
        val expected = mapOf("systembrowse" to 52L, "quicksysselect" to 52L, "select" to 152L, "back" to 152L, "scroll" to 52L, "favorite" to 318L, "launch" to 765L)
        for ((name, length) in expected) {
            assertEquals(name, length, File(directory, "$name.wav").inputStream().use { WavInfo.durationMs(it) })
        }
    }
}
