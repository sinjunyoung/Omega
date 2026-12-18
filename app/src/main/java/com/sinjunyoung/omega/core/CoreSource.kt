package com.sinjunyoung.omega.core

sealed interface CoreSource {
    val libraryName: String

    data class Libretro(override val libraryName: String, val systemAsset: String? = null) : CoreSource

    data class Omega(override val libraryName: String, val systemDownloads: List<SystemDownload> = emptyList()) : CoreSource
}

/** A file the core needs in the system folder, downloaded with the core from where its maker publishes it. */
data class SystemDownload(val url: String, val path: String)
