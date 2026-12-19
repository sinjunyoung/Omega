package com.sinjunyoung.omega.core

object CoreRegistry {
    private const val DOLPHIN_SYSTEM = "Dolphin.zip"

    // blueMSX reads its machines (BIOS included) and ROM database from Machines/ and Databases/ of the system folder.
    private const val BLUEMSX_SYSTEM = "blueMSX.zip"

    private val beetleBios = listOf("scph5500.bin", "scph5501.bin", "scph5502.bin")
    private val ps1Bios = beetleBios + listOf("scph1001.bin", "scph7001.bin", "scph101.bin")
    // The PS Vita system software, its preinstalled package and its fonts, from Sony's update servers; the core
    // installs them from system/vita3k the first time it starts (it tells them apart by "preinst" and "font")
    private val vitaFirmware = listOf(
        SystemDownload(
            "http://dus01.psv.update.playstation.net/update/psv/image/2022_0209/rel_f2c7b12fe85496ec88a0391b514d6e3b/PSVUPDAT.PUP",
            "vita3k/PSVUPDAT.PUP",
        ),
        SystemDownload(
            "http://dus01.psp2.update.playstation.net/update/psp2/image/2022_0209/pre_efd1ef6c1cc2fe92e72e9e783e421237/PSP2UPDAT.PUP",
            "vita3k/PSP2UPDAT_PREINST.PUP",
        ),
        SystemDownload(
            "http://dus01.psp2.update.playstation.net/update/psp2/image/2019_0924/sd_8b5f60b56c3da8365b973dba570c53a5/PSP2UPDAT.PUP",
            "vita3k/PSP2UPDAT_FONT.PUP",
        ),
    )

    /** CloneCD, Alcohol and cdrdao descriptions: Genesis Plus GX, PicoDrive and ARMSX2 (VMManager::IsDiscFileName) open none of them. */
    // PS3 system software 4.93 from playstation.com (the link of its PS3 system software page). The core installs it
    // into system/rpcs3/dev_flash the first time it runs; RPCS3 needs the console's own system files to run games.
    private val ps3Firmware = listOf(
        SystemDownload(
            "http://dus01.ps3.update.playstation.net/update/ps3/image/us/2026_0318_a2b60b6ac1d2e49e230144345616927c/PS3UPDAT.PUP",
            "rpcs3/PS3UPDAT.PUP",
        ),
    )
    private val CD_DESCRIPTIONS = setOf("ccd", "mds", "toc")
    private val segaCdBios = listOf("bios_CD_J.bin", "bios_CD_U.bin", "bios_CD_E.bin")
    private val beetleSaturnBios = listOf("sega_101.bin", "mpr-17933.bin")
    private val saturnBios = listOf("saturn_bios.bin") + beetleSaturnBios
    private val fmsxBios = listOf(BiosCatalog.FMSX_MSX2P)

    // Both PC Engine cores boot CD games with System Card 3 by default (pce_fast_cdbios, geargrafx_cdrom_bios); a Games
    // Express disc takes gexpress.pce, which each finds by itself.
    private val pceCdBios = listOf(BiosCatalog.PCE_SYSCARD3)

    val all: List<CoreDescriptor> = listOf(
        CoreDescriptor("mesen", "Mesen", GameSystem.NES, CoreSource.Libretro("mesen_libretro_android.so")),
        CoreDescriptor("fceumm", "FCEUmm", GameSystem.NES, CoreSource.Libretro("fceumm_libretro_android.so")),
        CoreDescriptor("bsnes", "bsnes", GameSystem.SNES, CoreSource.Libretro("bsnes_libretro_android.so")),
        CoreDescriptor("snes9x", "Snes9x", GameSystem.SNES, CoreSource.Libretro("snes9x_libretro_android.so")),
        CoreDescriptor("sameboy-gb", "SameBoy", GameSystem.GB, CoreSource.Libretro("sameboy_libretro_android.so")),
        CoreDescriptor("gambatte-gb", "Gambatte", GameSystem.GB, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("sameboy-gbc", "SameBoy", GameSystem.GBC, CoreSource.Libretro("sameboy_libretro_android.so")),
        CoreDescriptor("gambatte-gbc", "Gambatte", GameSystem.GBC, CoreSource.Libretro("gambatte_libretro_android.so")),
        CoreDescriptor("mgba", "mGBA", GameSystem.GBA, CoreSource.Libretro("mgba_libretro_android.so")),
        CoreDescriptor("mupen64plus-next", "Mupen64Plus-Next", GameSystem.N64, CoreSource.Libretro("mupen64plus_next_gles3_libretro_android.so")),
        CoreDescriptor("genesis-plus-gx-sms", "Genesis Plus GX", GameSystem.SMS, CoreSource.Libretro("genesis_plus_gx_libretro_android.so")),
        CoreDescriptor("picodrive-sms", "PicoDrive", GameSystem.SMS, CoreSource.Libretro("picodrive_libretro_android.so")),
        CoreDescriptor("genesis-plus-gx-gg", "Genesis Plus GX", GameSystem.GG, CoreSource.Libretro("genesis_plus_gx_libretro_android.so")),
        CoreDescriptor("picodrive-gg", "PicoDrive", GameSystem.GG, CoreSource.Libretro("picodrive_libretro_android.so")),
        CoreDescriptor("genesis-plus-gx", "Genesis Plus GX", GameSystem.GENESIS, CoreSource.Libretro("genesis_plus_gx_libretro_android.so")),
        CoreDescriptor(
            "beetle-psx-hw",
            "Beetle PSX HW",
            GameSystem.PS1,
            CoreSource.Libretro("mednafen_psx_hw_libretro_android.so"),
            requiredSystemFiles = beetleBios,
            regionalSystemFiles = mapOf(Region.JAPAN to "scph5500.bin", Region.AMERICA to "scph5501.bin", Region.EUROPE to "scph5502.bin"),
            unsupported = setOf("mds"),
        ),
        CoreDescriptor("swanstation", "SwanStation", GameSystem.PS1, CoreSource.Libretro("swanstation_libretro_android.so"), ps1Bios, unsupported = setOf("ccd", "toc")),
        CoreDescriptor("pcsx-rearmed", "PCSX-ReARMed", GameSystem.PS1, CoreSource.Libretro("pcsx_rearmed_libretro_android.so"), unsupported = setOf("mds")),
        CoreDescriptor("armsx2", "ARMSX2", GameSystem.PS2, CoreSource.Omega("libomega_armsx2.so"), unsupported = CD_DESCRIPTIONS),
        // ARMSX3 with rpcs3-libretro's layer (cores/armsx3). The console's hard disk (dev_hdd0: saves, trophies, installed
        // games) in saves/PS3/dev_hdd0 (armsx3-libretro.patch), the system software (dev_flash) in system/rpcs3. Discs only
        // as .iso (an encrypted Redump image with its .dkey or .key beside it)
        CoreDescriptor(
            "armsx3",
            "ARMSX3",
            GameSystem.PS3,
            CoreSource.Omega("libomega_armsx3.so", ps3Firmware),
            saveFolder = "PS3",
            unsupported = CD_DESCRIPTIONS + setOf("cue", "chd", "cso", "pbp", "gdi", "m3u"),
        ),
        CoreDescriptor("melonds", "melonDS", GameSystem.NDS, CoreSource.Omega("libomega_melonds.so")),
        CoreDescriptor("melonds-ds", "melonDS DS", GameSystem.NDS, CoreSource.Libretro("melondsds_libretro_android.so")),
        CoreDescriptor("azahar-rf", "Azahar RF", GameSystem.N3DS, CoreSource.Omega("libomega_azahar_rf.so")),
        CoreDescriptor("azahar", "Azahar", GameSystem.N3DS, CoreSource.Omega("libomega_azahar.so")),
        CoreDescriptor("ppsspp", "PPSSPP", GameSystem.PSP, CoreSource.Omega("libomega_ppsspp.so")),
        CoreDescriptor("vita3k", "Vita3K Plus", GameSystem.VITA, CoreSource.Omega("libomega_vita3k.so", vitaFirmware), saveFolder = "Vita"),
        CoreDescriptor("fbneo", "FinalBurn Neo", GameSystem.ARCADE, CoreSource.Omega("libomega_fbneo.so")),
        CoreDescriptor(
            "genesis-plus-gx-cd",
            "Genesis Plus GX",
            GameSystem.SEGACD,
            CoreSource.Libretro("genesis_plus_gx_libretro_android.so"),
            requiredSystemFiles = segaCdBios,
            unsupported = CD_DESCRIPTIONS,
        ),
        CoreDescriptor("picodrive-cd", "PicoDrive", GameSystem.SEGACD, CoreSource.Libretro("picodrive_libretro_android.so"), segaCdBios, unsupported = CD_DESCRIPTIONS),
        CoreDescriptor("yabasanshiro", "YabaSanshiro", GameSystem.SATURN, CoreSource.Libretro("yabasanshiro_libretro_android.so"), saturnBios, unsupported = setOf("toc")),
        CoreDescriptor("beetle-saturn", "Beetle Saturn", GameSystem.SATURN, CoreSource.Libretro("mednafen_saturn_libretro_android.so"), beetleSaturnBios, unsupported = setOf("mds")),
        CoreDescriptor("yabause", "Yabause", GameSystem.SATURN, CoreSource.Libretro("yabause_libretro_android.so"), saturnBios, unsupported = setOf("toc")),
        CoreDescriptor("flycast", "Flycast", GameSystem.DC, CoreSource.Libretro("flycast_libretro_android.so")),
        CoreDescriptor("flycast-naomi", "Flycast", GameSystem.NAOMI, CoreSource.Libretro("flycast_libretro_android.so"), listOf("dc/naomi.zip")),
        CoreDescriptor("flycast-naomi2", "Flycast", GameSystem.NAOMI2, CoreSource.Libretro("flycast_libretro_android.so"), listOf("dc/naomi2.zip")),
        CoreDescriptor("dolphin-gc", "Dolphin", GameSystem.GC, CoreSource.Libretro("dolphin_libretro_android.so", DOLPHIN_SYSTEM)),
        CoreDescriptor("dolphin-wii", "Dolphin", GameSystem.WII, CoreSource.Libretro("dolphin_libretro_android.so", DOLPHIN_SYSTEM)),
        CoreDescriptor("beetle-wswan-ws", "Beetle Cygne", GameSystem.WS, CoreSource.Libretro("mednafen_wswan_libretro_android.so")),
        CoreDescriptor("beetle-wswan-wsc", "Beetle Cygne", GameSystem.WSC, CoreSource.Libretro("mednafen_wswan_libretro_android.so")),
        CoreDescriptor("beetle-ngp-ngp", "Beetle NeoPop", GameSystem.NGP, CoreSource.Libretro("mednafen_ngp_libretro_android.so")),
        CoreDescriptor("race-ngp", "RACE", GameSystem.NGP, CoreSource.Libretro("race_libretro_android.so")),
        CoreDescriptor("beetle-ngp-ngpc", "Beetle NeoPop", GameSystem.NGPC, CoreSource.Libretro("mednafen_ngp_libretro_android.so")),
        CoreDescriptor("race-ngpc", "RACE", GameSystem.NGPC, CoreSource.Libretro("race_libretro_android.so")),
        CoreDescriptor("beetle-pce-fast", "Beetle PCE Fast", GameSystem.PCE, CoreSource.Libretro("mednafen_pce_fast_libretro_android.so")),
        CoreDescriptor("geargrafx", "Geargrafx", GameSystem.PCE, CoreSource.Libretro("geargrafx_libretro_android.so")),
        CoreDescriptor(
            "beetle-pce-fast-cd",
            "Beetle PCE Fast",
            GameSystem.PCECD,
            CoreSource.Libretro("mednafen_pce_fast_libretro_android.so"),
            pceCdBios,
            unsupported = setOf("mds"),
        ),
        // Geargrafx opens .cue and .chd only (its core info): a game in a CloneCD, cdrdao or m3u description goes to Beetle.
        CoreDescriptor("geargrafx-cd", "Geargrafx", GameSystem.PCECD, CoreSource.Libretro("geargrafx_libretro_android.so"), pceCdBios, unsupported = CD_DESCRIPTIONS + "m3u"),
        CoreDescriptor("bluemsx", "blueMSX", GameSystem.MSX, CoreSource.Libretro("bluemsx_libretro_android.so", BLUEMSX_SYSTEM)),
        CoreDescriptor("fmsx", "fMSX", GameSystem.MSX, CoreSource.Libretro("fmsx_libretro_android.so"), fmsxBios),
        CoreDescriptor("np2kai", "Neko Project II Kai", GameSystem.PC98, CoreSource.Libretro("np2kai_libretro_android.so")),
        CoreDescriptor("easyrpg", "EasyRPG Player", GameSystem.EASYRPG, CoreSource.Libretro("easyrpg_libretro_android.so")),
        CoreDescriptor("mkxp-z", "mkxp-z", GameSystem.RGSS, CoreSource.Omega("libomega_mkxpz.so")),
        CoreDescriptor("hakux", "hakuX", GameSystem.XBOX, CoreSource.Omega("libomega_hakux.so"), saveFolder = "Xbox"),
        CoreDescriptor("cemu", "Cemu", GameSystem.WIIU, CoreSource.Omega("libomega_cemu.so")),
        // The console's storage (saves, profiles, title updates, DLC) in saves/Xbox360/content (content-in-save-dir.patch)
        // Discs only as .iso or an m3u of them (its core info: iso, xex, zar, xcp, m3u)
        CoreDescriptor(
            "xenia",
            "Xenia Edge",
            GameSystem.XBOX360,
            CoreSource.Omega("libomega_xenia.so"),
            saveFolder = "Xbox360",
            unsupported = CD_DESCRIPTIONS + setOf("cue", "chd", "cso", "pbp", "gdi"),
        ),
    )

    fun coresFor(system: GameSystem): List<CoreDescriptor> = all.filter { it.system == system }

    fun recommendedFor(system: GameSystem): CoreDescriptor? = coresFor(system).firstOrNull()

    fun byId(system: GameSystem, id: String?): CoreDescriptor? = coresFor(system).firstOrNull { it.id == id }
}
