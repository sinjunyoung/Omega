package com.sinjunyoung.omega.ui.esde

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Typeface
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import com.caverock.androidsvg.SVG
import com.sinjunyoung.omega.esde.Vec2
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

class EsdeAssets {
    private val sizes = HashMap<String, Vec2?>()
    private val svgs = HashMap<String, SVG?>()
    private val bitmaps = object : LruCache<String, ImageBitmap>(BITMAP_CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    private val fonts = HashMap<String, FontFamily>()

    @Synchronized
    fun sourceSize(path: String): Vec2? = sizes.getOrPut(path) {
        val file = File(path)
        if (!file.isFile) {
            return@getOrPut null
        }
        if (isSvg(path)) {
            val svg = svg(path) ?: return@getOrPut null
            runCatching {
                val box = svg.documentViewBox
                val width = svg.documentWidth.takeIf { it > 0f } ?: box?.width() ?: 0f
                val height = svg.documentHeight.takeIf { it > 0f } ?: box?.height() ?: 0f
                if (width > 0f && height > 0f) Vec2(width, height) else null
            }.getOrNull()
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, options)
            if (options.outWidth > 0 && options.outHeight > 0) Vec2(options.outWidth.toFloat(), options.outHeight.toFloat()) else null
        }
    }

    fun bitmap(path: String, width: Float, height: Float): ImageBitmap? {
        val targetWidth = max(1, width.roundToInt())
        val targetHeight = max(1, height.roundToInt())
        val key = if (isSvg(path)) "$path@${targetWidth}x$targetHeight" else path + "@" + sampleFor(path, targetWidth, targetHeight)
        synchronized(bitmaps) {
            bitmaps.get(key)?.let { return it }
        }
        val decoded = runCatching {
            if (isSvg(path)) renderSvg(path, targetWidth, targetHeight) else decode(path, targetWidth, targetHeight)
        }.getOrNull() ?: return null
        val image = decoded.asImageBitmap()
        synchronized(bitmaps) {
            bitmaps.put(key, image)
        }
        return image
    }

    @Synchronized
    fun font(path: String?): FontFamily {
        val key = path.orEmpty()
        return fonts.getOrPut(key) {
            val typeface = path?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
            if (typeface != null) FontFamily(typeface) else FontFamily.Default
        }
    }

    private fun isSvg(path: String): Boolean = path.endsWith(".svg", ignoreCase = true)

    @Synchronized
    private fun svg(path: String): SVG? = svgs.getOrPut(path) {
        runCatching {
            val text = File(path).readText()
            val svg = SVG.getFromString(expandEntities(text))
            // AndroidSVG gives back an empty document instead of failing when it can't parse a file.
            svg.takeIf { runCatching { it.documentViewBox; true }.getOrDefault(false) }
        }.getOrNull()
    }

    private fun renderSvg(path: String, width: Int, height: Int): Bitmap? {
        val svg = svg(path) ?: return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        synchronized(svg) {
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            if (svg.documentViewBox == null) {
                sourceSize(path)?.let { svg.setDocumentViewBox(0f, 0f, it.x, it.y) }
            }
            svg.documentPreserveAspectRatio = com.caverock.androidsvg.PreserveAspectRatio.STRETCH
            svg.renderToCanvas(Canvas(bitmap))
        }
        return bitmap
    }

    private fun sampleFor(path: String, width: Int, height: Int): Int {
        val source = sourceSize(path) ?: return 1
        var sample = 1
        while (source.x / (sample * 2) >= width && source.y / (sample * 2) >= height) {
            sample *= 2
        }
        return sample
    }

    private fun decode(path: String, width: Int, height: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inSampleSize = sampleFor(path, width, height) }
        return BitmapFactory.decodeFile(path, options)
    }

    companion object {
        private val entityDeclaration = Regex("""<!ENTITY\s+([^\s%"]+)\s+(["'])(.*?)\2\s*>""", RegexOption.DOT_MATCHES_ALL)
        private val internalSubset = Regex("""<!DOCTYPE[^\[>]*\[.*?]\s*>""", RegexOption.DOT_MATCHES_ALL)

        /**
         * SVGs saved by Illustrator declare entities in the DOCTYPE (xmlns values like &ns_svg;), which AndroidSVG can't parse;
         * ES-DE's renderer reads them. The declarations are applied here and the DOCTYPE dropped.
         */
        fun expandEntities(text: String): String {
            if (!text.contains("<!ENTITY")) {
                return text
            }
            val entities = entityDeclaration.findAll(text).associate { it.groupValues[1] to it.groupValues[3] }
            var result = internalSubset.replace(text, "")
            for ((name, value) in entities) {
                result = result.replace("&$name;", value)
            }
            return result
        }

        private const val BITMAP_CACHE_BYTES = 96 * 1024 * 1024
    }
}
