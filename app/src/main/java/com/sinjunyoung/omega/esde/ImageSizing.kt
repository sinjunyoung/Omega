package com.sinjunyoung.omega.esde

import kotlin.math.max
import kotlin.math.min

enum class SizeMode { NATURAL, RESIZE, MAX, CROP }

data class ImageFrame(
    val size: Vec2,
    val cropLeft: Float = 0f,
    val cropTop: Float = 0f,
    val cropRight: Float = 0f,
    val cropBottom: Float = 0f,
)

object ImageSizing {
    fun frame(texture: Vec2, target: Vec2, mode: SizeMode, cropPos: Vec2, screenWidth: Float, screenHeight: Float, tiled: Boolean = false): ImageFrame {
        if (texture.x <= 0f || texture.y <= 0f) {
            return ImageFrame(target)
        }
        var width: Float
        var height: Float
        if (tiled) {
            width = target.x
            height = target.y
        } else when (mode) {
            SizeMode.MAX -> {
                width = texture.x
                height = texture.y
                val scaleX = target.x / width
                val scaleY = target.y / height
                if (scaleX < scaleY) {
                    width *= scaleX
                    height = min(height * scaleX, target.y)
                } else {
                    height *= scaleY
                    width = min(height / texture.y * texture.x, target.x)
                }
            }
            SizeMode.CROP -> {
                val factor = max(target.x / texture.x, target.y / texture.y)
                width = texture.x * factor
                height = texture.y * factor
            }
            SizeMode.RESIZE, SizeMode.NATURAL -> {
                width = if (target == Vec2.Zero) texture.x else target.x
                height = if (target == Vec2.Zero) texture.y else target.y
                if (target.x == 0f && target.y != 0f) {
                    height = target.y
                    width = height / texture.y * texture.x
                } else if (target.x != 0f && target.y == 0f) {
                    height = target.x / texture.x * texture.y
                    width = height / texture.y * texture.x
                }
            }
        }
        width = width.coerceIn(1f, screenWidth * 3f)
        height = height.coerceIn(1f, screenHeight * 3f)
        if (mode != SizeMode.CROP || tiled) {
            return ImageFrame(Vec2(width, height))
        }
        val roundedHeight = Affine.round(height)
        val roundedWidth = Affine.round(width)
        return if (roundedHeight > Affine.round(target.y)) {
            val cropSize = 1f - Affine.round(target.y) / roundedHeight
            val offset = if (cropPos.y != 0.5f) cropSize * (cropPos.y + 0.5f) - cropSize else 0f
            ImageFrame(Vec2(width, height - height * cropSize), cropTop = cropSize / 2f + offset, cropBottom = cropSize / 2f - offset)
        } else {
            val cropSize = 1f - Affine.round(target.x) / roundedWidth
            val offset = if (cropPos.x != 0.5f) cropSize * (cropPos.x + 0.5f) - cropSize else 0f
            ImageFrame(Vec2(width - width * cropSize, height), cropLeft = cropSize / 2f + offset, cropRight = cropSize / 2f - offset)
        }
    }
}
