package com.sinjunyoung.omega.esde

import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream

/**
 * Length of a RIFF WAVE sample from its header: ES-DE asks whether a navigation sound is still playing (textlist scrolling
 * skips the scroll sound then), and SoundPool can't tell, so the player times it.
 */
object WavInfo {
    /** Milliseconds of audio in [input], or null when it isn't a WAVE file with a fmt and a data chunk. */
    fun durationMs(input: InputStream): Long? {
        val data = DataInputStream(input.buffered())
        return try {
            if (tag(data) != "RIFF") {
                return null
            }
            int(data)
            if (tag(data) != "WAVE") {
                return null
            }
            var byteRate = 0L
            while (true) {
                val id = tag(data)
                val size = int(data)
                when (id) {
                    "fmt " -> {
                        short(data)
                        short(data)
                        int(data)
                        byteRate = int(data)
                        skip(data, size - 12 + (size and 1L))
                    }
                    "data" -> return if (byteRate > 0) size * 1000 / byteRate else null
                    else -> skip(data, size + (size and 1L))
                }
            }
            null
        } catch (e: EOFException) {
            null
        }
    }

    private fun tag(data: DataInputStream): String {
        val bytes = ByteArray(4)
        data.readFully(bytes)
        return String(bytes, Charsets.US_ASCII)
    }

    private fun int(data: DataInputStream): Long {
        val b = ByteArray(4)
        data.readFully(b)
        return (b[0].toLong() and 0xFF) or ((b[1].toLong() and 0xFF) shl 8) or ((b[2].toLong() and 0xFF) shl 16) or ((b[3].toLong() and 0xFF) shl 24)
    }

    private fun short(data: DataInputStream): Int {
        val b = ByteArray(2)
        data.readFully(b)
        return (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)
    }

    private fun skip(data: DataInputStream, count: Long) {
        var left = count
        while (left > 0) {
            val skipped = data.skip(left)
            if (skipped <= 0) {
                data.readByte()
                left--
            } else {
                left -= skipped
            }
        }
    }
}
