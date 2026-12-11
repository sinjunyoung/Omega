package com.sinjunyoung.omega.core

object CoreRegistry {
    val all: List<CoreDescriptor> = listOf(
        CoreDescriptor("fceumm", "FCEUmm", GameSystem.NES, CoreSource.Libretro("fceumm_libretro_android.so")),
        CoreDescriptor("snes9x", "Snes9x", GameSystem.SNES, CoreSource.Libretro("snes9x_libretro_android.so")),
        CoreDescriptor("sameboy-gb", "SameBoy", GameSystem.GB, CoreSource.Libretro("sameboy_libretro_android.so")),
        CoreDescriptor("sameboy-gbc", "SameBoy", GameSystem.GBC, CoreSource.Libretro("sameboy_libretro_android.so")),
        CoreDescriptor("gambatte-gb", "Gambatte", GameSystem.GB, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("gambatte-gbc", "Gambatte", GameSystem.GBC, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("mgba", "mGBA", GameSystem.GBA, CoreSource.Libretro("mgba_libretro_android.so")),
        CoreDescriptor("mupen64plus-next", "Mupen64Plus-Next", GameSystem.N64, CoreSource.Libretro("mupen64plus_next_gles3_libretro_android.so")),
        CoreDescriptor("genesis-plus-gx", "Genesis Plus GX", GameSystem.GENESIS, CoreSource.Libretro("genesis_plus_gx_libretro_android.so")),
        CoreDescriptor("swanstation", "SwanStation", GameSystem.PS1, CoreSource.Libretro("swanstation_libretro_android.so")),
        CoreDescriptor("pcsx-rearmed", "PCSX-ReARMed", GameSystem.PS1, CoreSource.Libretro("pcsx_rearmed_libretro_android.so")),
        CoreDescriptor("beetle-psx-hw", "Beetle PSX HW", GameSystem.PS1, CoreSource.Libretro("mednafen_psx_hw_libretro_android.so")),
        CoreDescriptor("melonds-ds", "melonDS DS", GameSystem.NDS, CoreSource.Libretro("melondsds_libretro_android.so")),
        CoreDescriptor("melonds", "melonDS", GameSystem.NDS, CoreSource.Libretro("melonds_libretro_android.so")),
        CoreDescriptor("ppsspp", "PPSSPP", GameSystem.PSP, CoreSource.Bundled("omega_ppsspp")),
        CoreDescriptor("fbneo", "FinalBurn Neo", GameSystem.ARCADE, CoreSource.Libretro("fbneo_libretro_android.so")),
    )

    fun coresFor(system: GameSystem): List<CoreDescriptor> = all.filter { it.system == system }

    fun defaultFor(system: GameSystem): CoreDescriptor? = coresFor(system).firstOrNull()
}
