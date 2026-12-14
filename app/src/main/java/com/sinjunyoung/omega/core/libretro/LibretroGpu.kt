package com.sinjunyoung.omega.core.libretro

object LibretroGpu {
    fun select(directory: String, library: String, hookDirectory: String, tempDirectory: String) {
        LibretroNative.setGpuDriver(directory, library, hookDirectory, tempDirectory)
    }

    fun info(): String? = LibretroNative.gpuDriverInfo()
}
