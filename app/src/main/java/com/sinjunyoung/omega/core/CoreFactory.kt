package com.sinjunyoung.omega.core

import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.download.CoreDownloader
import com.sinjunyoung.omega.core.libretro.LibretroCore

class UnsupportedCoreException(val descriptor: CoreDescriptor) : Exception(descriptor.displayName)

class CoreFactory(private val paths: AppPaths) {
    private val downloader = CoreDownloader(paths)

    suspend fun create(descriptor: CoreDescriptor, onSystemFiles: () -> Unit = {}, onProgress: (Float) -> Unit): EmulatorCore =
        LibretroCore(descriptor, downloader.ensure(descriptor.source, onProgress, onSystemFiles))
}
