package com.sinjunyoung.omega.core

sealed interface CoreSource {
    val libraryName: String

    data class Libretro(override val libraryName: String, val systemAsset: String? = null) : CoreSource

    data class Omega(override val libraryName: String) : CoreSource
}
