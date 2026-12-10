package com.sinjunyoung.omni.core

object CoreRegistry {
    val all: List<CoreDescriptor> = listOf(
        CoreDescriptor("fceumm", "FCEUmm", GameSystem.NES, CoreSource.Libretro("fceumm_libretro_android.so")),
        CoreDescriptor("snes9x", "Snes9x", GameSystem.SNES, CoreSource.Libretro("snes9x_libretro_android.so")),
        CoreDescriptor("gambatte-gb", "Gambatte", GameSystem.GB, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("gambatte-gbc", "Gambatte", GameSystem.GBC, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("mgba", "mGBA", GameSystem.GBA, CoreSource.Libretro("mgba_libretro_android.so")),
        CoreDescriptor("mupen64plus-next", "Mupen64Plus-Next", GameSystem.N64, CoreSource.Libretro("mupen64plus_next_gles3_libretro_android.so")),
        CoreDescriptor("genesis-plus-gx", "Genesis Plus GX", GameSystem.GENESIS, CoreSource.Libretro("genesis_plus_gx_libretro_android.so")),
        CoreDescriptor("melonds", "melonDS", GameSystem.NDS, CoreSource.Bundled("omni_melonds")),
        CoreDescriptor("duckstation", "DuckStation (GPLv3)", GameSystem.PS1, CoreSource.Bundled("omni_duckstation")),
    )

    fun coresFor(system: GameSystem): List<CoreDescriptor> = all.filter { it.system == system }

    fun defaultFor(system: GameSystem): CoreDescriptor? = coresFor(system).firstOrNull()
}
