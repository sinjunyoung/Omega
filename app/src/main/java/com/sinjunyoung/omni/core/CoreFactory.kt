package com.sinjunyoung.omni.core

import com.sinjunyoung.omni.AppPaths
import com.sinjunyoung.omni.core.download.CoreDownloader
import com.sinjunyoung.omni.core.libretro.LibretroCore

class UnsupportedCoreException(val descriptor: CoreDescriptor) : Exception(descriptor.displayName)

class CoreFactory(paths: AppPaths) {
    private val downloader = CoreDownloader(paths)

    suspend fun create(descriptor: CoreDescriptor, onProgress: (Float) -> Unit): EmulatorCore =
        when (val source = descriptor.source) {
            is CoreSource.Libretro -> LibretroCore(descriptor, downloader.ensure(source, onProgress))
            is CoreSource.Bundled -> throw UnsupportedCoreException(descriptor)
        }
}
