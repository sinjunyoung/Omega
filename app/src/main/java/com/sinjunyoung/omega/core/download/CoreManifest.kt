package com.sinjunyoung.omega.core.download

data class CoreManifest(
    val libraryName: String,
    val sha256: String,
    val origin: String,
    val installedAt: Long,
)
