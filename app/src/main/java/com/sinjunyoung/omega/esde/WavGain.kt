package com.sinjunyoung.omega.esde

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

/**
 * A louder copy of a PCM WAVE file, for navigation sounds made as quiet clicks. Samples are multiplied by the gain and
 * anything above [KNEE] is bent smoothly toward full scale instead of clipping hard. Only 8- and 16-bit PCM; anything
 * else gives null and is played as it is.
 */
object WavGain {
    private const val KNEE = 0.8f

    fun amplify(wav: ByteArray, gain: Float): ByteArray? {
        if (wav.size < 12 || String(wav, 0, 4, Charsets.US_ASCII) != "RIFF" || String(wav, 8, 4, Charsets.US_ASCII) != "WAVE") {
            return null
        }
        var offset = 12
        var bits = 0
        var format = 0
        var formatFound = false
        while (offset + 8 <= wav.size) {
            val id = String(wav, offset, 4, Charsets.US_ASCII)
            val size = int(wav, offset + 4)
            val body = offset + 8
            if (size < 0 || body + size > wav.size) {
                return null
            }
            when (id) {
                "fmt " -> {
                    if (size < 16) {
                        return null
                    }
                    format = short(wav, body)
                    bits = short(wav, body + 14)
                    formatFound = true
                }
                "data" -> {
                    if (!formatFound || format != 1 || (bits != 8 && bits != 16)) {
                        return null
                    }
                    val out = wav.copyOf()
                    if (bits == 16) {
                        var i = body
                        while (i + 1 < body + size) {
                            val sample = (short(wav, i).toShort()).toInt() / 32768f
                            val value = (shape(sample * gain) * 32767f).roundToInt().coerceIn(-32768, 32767)
                            out[i] = value.toByte()
                            out[i + 1] = (value shr 8).toByte()
                            i += 2
                        }
                    } else {
                        for (i in body until body + size) {
                            val sample = ((wav[i].toInt() and 0xFF) - 128) / 128f
                            out[i] = ((shape(sample * gain) * 127f).roundToInt().coerceIn(-128, 127) + 128).toByte()
                        }
                    }
                    return out
                }
            }
            offset = body + size + (size and 1)
        }
        return null
    }

    /** Linear up to the knee, then a tanh curve that reaches full scale only at infinity. */
    fun shape(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude <= KNEE) {
            return value
        }
        val room = 1f - KNEE
        return sign(value) * (KNEE + room * tanh((magnitude - KNEE) / room))
    }

    private fun int(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or ((bytes[at + 2].toInt() and 0xFF) shl 16) or ((bytes[at + 3].toInt() and 0xFF) shl 24)

    private fun short(bytes: ByteArray, at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)
}
