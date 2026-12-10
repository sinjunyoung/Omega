package com.sinjunyoung.omega.core

sealed interface CoreSource {
    data class Libretro(val libraryName: String) : CoreSource

    data class Bundled(val nativeLibraryName: String) : CoreSource
}
