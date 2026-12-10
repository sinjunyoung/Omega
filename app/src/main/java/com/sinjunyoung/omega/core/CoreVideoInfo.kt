package com.sinjunyoung.omega.core

data class CoreVideoInfo(
    val baseWidth: Int,
    val baseHeight: Int,
    val aspectRatio: Float,
    val frameRate: Double,
    val sampleRate: Double,
)
