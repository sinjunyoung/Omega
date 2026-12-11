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
                val extracted = java.io.File(paths.nativeLibraries, "lib${source.nativeLibraryName}.so")
                LibretroCore(descriptor, if (extracted.isFile) extracted else java.io.File("lib${source.nativeLibraryName}.so"))
            }
        }
}
