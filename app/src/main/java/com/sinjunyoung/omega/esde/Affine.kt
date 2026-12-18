package com.sinjunyoung.omega.esde

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class Affine(
    val a: Float = 1f,
    val b: Float = 0f,
    val c: Float = 0f,
    val d: Float = 1f,
    val tx: Float = 0f,
    val ty: Float = 0f,
) {
    fun translate(x: Float, y: Float): Affine = copy(tx = a * x + c * y + tx, ty = b * x + d * y + ty)

    fun scale(s: Float): Affine = copy(a = a * s, b = b * s, c = c * s, d = d * s)

    fun scale(sx: Float, sy: Float): Affine = copy(a = a * sx, b = b * sx, c = c * sy, d = d * sy)

    fun rotate(degrees: Float): Affine {
        val radians = Math.toRadians(degrees.toDouble())
        val cos = cos(radians).toFloat()
        val sin = sin(radians).toFloat()
        return copy(
            a = a * cos + c * sin,
            b = b * cos + d * sin,
            c = -a * sin + c * cos,
            d = -b * sin + d * cos,
        )
    }

    fun withTranslation(x: Float, y: Float): Affine = copy(tx = x, ty = y)

    fun mapX(x: Float, y: Float): Float = a * x + c * y + tx

    fun mapY(x: Float, y: Float): Float = b * x + d * y + ty

    fun invert(): Affine? {
        val det = a * d - b * c
        if (det == 0f) {
            return null
        }
        val ia = d / det
        val ib = -b / det
        val ic = -c / det
        val id = a / det
        return Affine(ia, ib, ic, id, -(ia * tx + ic * ty), -(ib * tx + id * ty))
    }

    fun contains(width: Float, height: Float, x: Float, y: Float): Boolean {
        val inverse = invert() ?: return false
        val localX = inverse.mapX(x, y)
        val localY = inverse.mapY(x, y)
        return localX in 0f..width && localY in 0f..height
    }

    fun values(): FloatArray = floatArrayOf(a, c, tx, b, d, ty, 0f, 0f, 1f)

    companion object {
        val Identity = Affine()

        fun round(value: Float): Float = if (value >= 0f) value.roundToInt().toFloat() else -((-value).roundToInt().toFloat())
    }
}
