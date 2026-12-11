package com.sinjunyoung.omega.core

import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.download.CoreDownloader
import com.sinjunyoung.omega.core.libretro.LibretroCore

class UnsupportedCoreException(val descriptor: CoreDescriptor) : Exception(descriptor.displayName)

class CoreFactory(private val paths: AppPaths) {
    private val downloader = CoreDownloader(paths)

    suspend fun create(descriptor: CoreDescriptor, onProgress: (Float) -> Unit): EmulatorCore =
        when (val source = descriptor.source) {
            is CoreSource.Libretro -> LibretroCore(descriptor, downloader.ensure(source, onProgress))
            is CoreSource.Bundled -> {
                val library = java.io.File(paths.nativeLibraries, "lib${source.nativeLibraryName}.so")
                if (!library.isFile) {
                    throw UnsupportedCoreException(descriptor)
                }
                LibretroCore(descriptor, library)
            }
        }
}
