package com.sinjunyoung.omega.esde

import java.io.File

/** One image of a GIF: where it goes on the logical screen and how it is drawn and disposed. */
class GifFrameInfo(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val interlaced: Boolean,
    /** ARGB colors of the local color table, else the global one; null when the file has neither. */
    val palette: IntArray?,
    /** Palette index left undrawn, or -1. */
    val transparentIndex: Int,
    /** 0 unspecified, 1 leave, 2 restore to background, 3 restore to previous. */
    val disposal: Int,
    /** Delay in hundredths of a second. */
    val delay: Int,
    val lzwMinimumCodeSize: Int,
    /** Offset of the first data sub-block (its length byte). */
    val dataOffset: Int,
)

/**
 * A GIF file parsed into its frames, decoded on demand as FreeImage's GIF_PLAYBACK mode does for ES-DE's GIFAnimComponent:
 * every frame is the whole logical screen with the earlier frames composited under it, the background transparent (FreeImage
 * fills it with the background color at alpha 0).
 */
class GifFile private constructor(
    private val data: ByteArray,
    val width: Int,
    val height: Int,
    val frames: List<GifFrameInfo>,
) {
    val frameCount: Int get() = frames.size

    /** FreeImage's FrameTime of the first frame, which is all ES-DE reads: the delay in milliseconds. */
    val firstFrameTime: Int get() = (frames.firstOrNull()?.delay ?: 0) * 10

    fun compositor(): GifCompositor = GifCompositor(this, data)

    companion object {
        /** 4096 x 4096: far above any theme's GIF, and 64 MiB of canvas. */
        private const val MAX_PIXELS = 4096L * 4096L

        fun parse(file: File): GifFile? = try {
            parse(file.readBytes())
        } catch (e: java.io.IOException) {
            null
        }

        /** Null when this isn't a GIF with at least one frame. A frame cut short at the end of the file is kept. */
        fun parse(data: ByteArray): GifFile? {
            if (data.size < 13) {
                return null
            }
            val signature = String(data, 0, 6, Charsets.US_ASCII)
            if (signature != "GIF87a" && signature != "GIF89a") {
                return null
            }
            val width = u16(data, 6)
            val height = u16(data, 8)
            val flags = data[10].toInt() and 0xFF
            var pos = 13
            var global: IntArray? = null
            if (flags and 0x80 != 0) {
                val count = 2 shl (flags and 0x07)
                if (pos + count * 3 > data.size) {
                    return null
                }
                global = palette(data, pos, count)
                pos += count * 3
            }
            val frames = ArrayList<GifFrameInfo>()
            var transparent = -1
            var disposal = 0
            var delay = 0
            while (pos < data.size) {
                when (data[pos].toInt() and 0xFF) {
                    0x21 -> {
                        if (pos + 1 >= data.size) {
                            break
                        }
                        val label = data[pos + 1].toInt() and 0xFF
                        pos += 2
                        if (label == 0xF9 && pos + 5 < data.size && (data[pos].toInt() and 0xFF) >= 4) {
                            val packed = data[pos + 1].toInt() and 0xFF
                            disposal = (packed shr 2) and 0x07
                            delay = u16(data, pos + 2)
                            transparent = if (packed and 0x01 != 0) data[pos + 4].toInt() and 0xFF else -1
                        }
                        pos = skipSubBlocks(data, pos)
                    }
                    0x2C -> {
                        if (pos + 10 > data.size) {
                            break
                        }
                        val left = u16(data, pos + 1)
                        val top = u16(data, pos + 3)
                        val frameWidth = u16(data, pos + 5)
                        val frameHeight = u16(data, pos + 7)
                        val packed = data[pos + 9].toInt() and 0xFF
                        pos += 10
                        var local: IntArray? = null
                        if (packed and 0x80 != 0) {
                            val count = 2 shl (packed and 0x07)
                            if (pos + count * 3 > data.size) {
                                break
                            }
                            local = palette(data, pos, count)
                            pos += count * 3
                        }
                        if (pos >= data.size) {
                            break
                        }
                        val minimumCodeSize = data[pos].toInt() and 0xFF
                        pos++
                        frames += GifFrameInfo(
                            left, top, frameWidth, frameHeight, packed and 0x40 != 0, local ?: global, transparent, disposal, delay,
                            minimumCodeSize, pos,
                        )
                        pos = skipSubBlocks(data, pos)
                        transparent = -1
                        disposal = 0
                        delay = 0
                    }
                    else -> break // 0x3B trailer, or garbage after the last frame.
                }
            }
            // The canvas and each frame's indices are arrays of the whole size: a broken header (up to 65535 squared)
            // would ask for gigabytes, or overflow an Int.
            if (frames.isEmpty() || width == 0 || height == 0 || width.toLong() * height > MAX_PIXELS ||
                frames.any { it.width.toLong() * it.height > MAX_PIXELS }
            ) {
                return null
            }
            return GifFile(data, width, height, frames)
        }

        private fun u16(data: ByteArray, at: Int): Int = (data[at].toInt() and 0xFF) or ((data[at + 1].toInt() and 0xFF) shl 8)

        private fun palette(data: ByteArray, at: Int, count: Int): IntArray = IntArray(count) { i ->
            val r = data[at + i * 3].toInt() and 0xFF
            val g = data[at + i * 3 + 1].toInt() and 0xFF
            val b = data[at + i * 3 + 2].toInt() and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        private fun skipSubBlocks(data: ByteArray, start: Int): Int {
            var pos = start
            while (pos < data.size) {
                val length = data[pos].toInt() and 0xFF
                pos += 1 + length
                if (length == 0) {
                    break
                }
            }
            return pos.coerceAtMost(data.size)
        }
    }
}

/**
 * Composites a GIF's frames in order on one canvas (ARGB, transparent where nothing was drawn). Going forward draws only
 * the frames in between; going back starts over from the first frame. Not thread-safe.
 */
class GifCompositor internal constructor(private val gif: GifFile, private val data: ByteArray) {
    private val width = gif.width
    private val height = gif.height
    private val canvas = IntArray(width * height)
    private var saved: IntArray? = null
    private var next = 0
    private var disposeFrame: GifFrameInfo? = null
    private val indices = ByteArray(gif.frames.maxOf { it.width * it.height })

    /** The canvas showing frame [index] (0 until frameCount). The array is reused by the next call. */
    fun frame(index: Int): IntArray {
        require(index in 0 until gif.frameCount)
        if (index < next) {
            canvas.fill(0)
            saved = null
            disposeFrame = null
            next = 0
        }
        while (next <= index) {
            draw(gif.frames[next])
            next++
        }
        return canvas
    }

    private fun draw(frame: GifFrameInfo) {
        // The previous frame's disposal happens just before this one is drawn.
        disposeFrame?.let { previous ->
            when (previous.disposal) {
                2 -> fill(previous)
                3 -> saved?.copyInto(canvas)
            }
        }
        if (frame.disposal == 3) {
            saved = (saved ?: IntArray(canvas.size)).also { canvas.copyInto(it) }
        }
        disposeFrame = frame
        val palette = frame.palette ?: return
        val count = Lzw.decode(data, frame.dataOffset, frame.lzwMinimumCodeSize, indices, frame.width * frame.height)
        for (i in 0 until count) {
            val index = indices[i].toInt() and 0xFF
            if (index == frame.transparentIndex || index >= palette.size) {
                continue
            }
            val row = rowOf(i / frame.width, frame)
            val x = frame.left + i % frame.width
            val y = frame.top + row
            if (x < width && y < height) {
                canvas[y * width + x] = palette[index]
            }
        }
    }

    /** The row of the frame the [pass]-th decoded row goes to. */
    private fun rowOf(pass: Int, frame: GifFrameInfo): Int {
        if (!frame.interlaced) {
            return pass
        }
        val h = frame.height
        val first = (h + 7) / 8
        val second = (h + 3) / 8
        val third = (h + 1) / 4
        return when {
            pass < first -> pass * 8
            pass < first + second -> (pass - first) * 8 + 4
            pass < first + second + third -> (pass - first - second) * 4 + 2
            else -> (pass - first - second - third) * 2 + 1
        }
    }

    private fun fill(frame: GifFrameInfo) {
        val right = minOf(width, frame.left + frame.width)
        val bottom = minOf(height, frame.top + frame.height)
        for (y in frame.top until bottom) {
            canvas.fill(0, y * width + frame.left, y * width + right)
        }
    }
}

/** GIF's variable-length LZW, read from data sub-blocks. */
internal object Lzw {
    private const val MAX_CODES = 4096

    /** Writes up to [limit] palette indices to [out]; returns how many. A broken stream ends the frame where it breaks. */
    fun decode(data: ByteArray, start: Int, minimumCodeSize: Int, out: ByteArray, limit: Int): Int {
        if (minimumCodeSize !in 1..11) {
            return 0
        }
        val prefix = ShortArray(MAX_CODES)
        val suffix = ByteArray(MAX_CODES)
        val firstOf = ByteArray(MAX_CODES)
        val lengthOf = ShortArray(MAX_CODES)
        val clear = 1 shl minimumCodeSize
        val end = clear + 1
        for (i in 0 until clear) {
            suffix[i] = i.toByte()
            firstOf[i] = i.toByte()
            lengthOf[i] = 1
        }
        var codeSize = minimumCodeSize + 1
        var available = clear + 2
        var previous = -1
        var written = 0

        var pos = start
        var blockLeft = 0
        var bits = 0
        var bitCount = 0
        while (written < limit) {
            while (bitCount < codeSize) {
                if (blockLeft == 0) {
                    if (pos >= data.size) {
                        return written
                    }
                    blockLeft = data[pos].toInt() and 0xFF
                    pos++
                    if (blockLeft == 0) {
                        return written
                    }
                }
                if (pos >= data.size) {
                    return written
                }
                bits = bits or ((data[pos].toInt() and 0xFF) shl bitCount)
                pos++
                blockLeft--
                bitCount += 8
            }
            val code = bits and ((1 shl codeSize) - 1)
            bits = bits ushr codeSize
            bitCount -= codeSize

            if (code == clear) {
                codeSize = minimumCodeSize + 1
                available = clear + 2
                previous = -1
                continue
            }
            if (code == end) {
                return written
            }
            if (previous == -1) {
                if (code >= clear) {
                    return written
                }
                out[written++] = suffix[code]
                previous = code
                continue
            }
            val emitted: Int
            if (code < available) {
                emitted = code
                if (available < MAX_CODES) {
                    add(prefix, suffix, firstOf, lengthOf, available, previous, firstOf[code])
                    available++
                }
            } else if (code == available && available < MAX_CODES) {
                add(prefix, suffix, firstOf, lengthOf, available, previous, firstOf[previous])
                available++
                emitted = code
            } else {
                return written
            }
            written = emit(emitted, prefix, suffix, lengthOf, out, written, limit)
            previous = code
            if (available == (1 shl codeSize) && codeSize < 12) {
                codeSize++
            }
        }
        return written
    }

    private fun add(prefix: ShortArray, suffix: ByteArray, firstOf: ByteArray, lengthOf: ShortArray, code: Int, previous: Int, last: Byte) {
        prefix[code] = previous.toShort()
        suffix[code] = last
        firstOf[code] = firstOf[previous]
        lengthOf[code] = (lengthOf[previous] + 1).toShort()
    }

    private fun emit(code: Int, prefix: ShortArray, suffix: ByteArray, lengthOf: ShortArray, out: ByteArray, at: Int, limit: Int): Int {
        val length = lengthOf[code].toInt()
        var c = code
        var i = at + length - 1
        while (i >= at) {
            if (i < limit) {
                out[i] = suffix[c]
            }
            c = prefix[c].toInt()
            i--
        }
        return minOf(at + length, limit)
    }
}
