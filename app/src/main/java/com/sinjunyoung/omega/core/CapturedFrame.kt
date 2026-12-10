package com.sinjunyoung.omega.core

import android.graphics.Bitmap

class CapturedFrame(val width: Int, val height: Int, val pixels: IntArray) {
    fun toBitmap(): Bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}
