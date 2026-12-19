package com.sinjunyoung.omega.core

import com.sinjunyoung.omega.R
import java.io.File

data class BiosFile(
    val path: String,
    val noteRes: Int? = null,
    val md5: Set<String> = emptySet(),
) {
    val fileName: String get() = path.substringAfterLast('/')

    fun isPresent(systemDir: File, searchDirs: Collection<File> = emptyList()): Boolean =
        File(systemDir, path).isFile || searchDirs.any { File(it, fileName).isFile }
}

object BiosCatalog {
    private val PS1 = listOf(
        BiosFile("scph5500.bin", R.string.bios_region_japan, setOf("8dd7d5296a650fac7319bce665a6a53c")),
        BiosFile("scph5501.bin", R.string.bios_region_america, setOf("490f666e1afb15b7362b406ed1cea246")),
        BiosFile("scph5502.bin", R.string.bios_region_europe, setOf("32736f17079d0b2b7024407c39bd3050")),
        BiosFile("scph1001.bin", R.string.bios_region_america, setOf("924e392ed05558ffdb115408c263dccf")),
        BiosFile("scph7001.bin", R.string.bios_region_america, setOf("1e68c231d0896b7eadcad1d7d8e76129")),
        BiosFile("scph101.bin", R.string.bios_region_america, setOf("6e3735ff4c7dc899ee98981385f6f3d0")),
    )

    private val SEGACD = listOf(
        BiosFile("bios_CD_J.bin", R.string.bios_region_japan, setOf("278a9397d192149e84e820ac621a8edd")),
        BiosFile("bios_CD_U.bin", R.string.bios_region_america, setOf("2efd74e3232ff260e371b99f84024f7f")),
        BiosFile("bios_CD_E.bin", R.string.bios_region_europe, setOf("e66fa1dc5820d254611fdcdba0662372")),
    )

    private val SATURN = listOf(
        BiosFile("saturn_bios.bin", R.string.bios_region_america),
        BiosFile("sega_101.bin", R.string.bios_region_japan, setOf("85ec9ca47d8f6807718151cbcca8b964")),
        BiosFile("mpr-17933.bin", R.string.bios_region_america, setOf("3240872c70984b6cbfda1586cab68dbe")),
    )

    private val DREAMCAST = listOf(
        BiosFile("dc/dc_boot.bin", md5 = setOf("e10c53c2f8b90bab96ead2d368858623")),
        BiosFile("dc/dc_flash.bin", md5 = setOf("0a93f7940c455905bea6e392dfde92a4")),
    )

    private val NAOMI = listOf(BiosFile("dc/naomi.zip"))

    private val NAOMI2 = listOf(BiosFile("dc/naomi2.zip"))

    // System Card 3 is the default of both PC Engine cores; the older cards and the Games Express card are for the few
    // discs that need them, and the cores find those by name when a game asks.
    const val PCE_SYSCARD3 = "syscard3.pce"

    private val PCECD = listOf(
        BiosFile(PCE_SYSCARD3, R.string.bios_note_pce_syscard3, setOf("38179df8f4ac870017db21ebcbf53114")),
        BiosFile("syscard2.pce", R.string.bios_note_pce_optional, setOf("3cdd6614a918616bfc41c862e889dd79")),
        BiosFile("syscard1.pce", R.string.bios_note_pce_optional, setOf("2b7ccb3d86baa18f6402c176f3065082")),
        BiosFile("gexpress.pce", R.string.bios_note_pce_gexpress, setOf("6d2cb14fc3e1f65ceb135633d1694122")),
    )

    // The PS2 core reads its BIOS from pcsx2/bios inside the system folder.
    private const val PS2_FOLDER = "pcsx2/bios"

    private val PS2 = listOf(
        "scph10000.bin", "scph30004r.bin", "scph39001.bin", "scph50000.bin", "scph70012.bin", "scph77001.bin", "scph90001.bin",
    ).map { BiosFile("$PS2_FOLDER/$it") }

    // Dumps come with many names (SCPH-70012.bin, scph70012.rom, ...), so any SCPH-model file is accepted.
    private val PS2_NAME = Regex("^scph[-_ ]?(\\d{5}[a-z]?)\\.(bin|rom\\d?)$")

    // fMSX loads these by exact name from the system folder; blueMSX brings its own BIOS and needs none of them.
    const val FMSX_MSX2P = "MSX2P.ROM"

    private val MSX = listOf(
        BiosFile(FMSX_MSX2P, R.string.bios_note_fmsx),
        BiosFile("MSX2PEXT.ROM", R.string.bios_note_fmsx),
        BiosFile("DISK.ROM", R.string.bios_note_fmsx_disk),
    )

    // Cemu reads the Wii U disc keys from Cemu/keys.txt in the system folder; only .wud and .wux images need them.
    private val WIIU_KEYS = BiosFile("Cemu/keys.txt", R.string.bios_note_wiiu_keys)

    private val NAMED = PS1 + PS2 + PCECD + SEGACD + SATURN + DREAMCAST + NAOMI + NAOMI2 + MSX + WIIU_KEYS

    /** Platforms whose needed files are keys rather than a BIOS, so the menus call them key files. */
    fun usesKeys(system: GameSystem): Boolean = system == GameSystem.WIIU

    fun isKeys(fileName: String): Boolean = fileName == WIIU_KEYS.fileName

    private const val ARCADE_FOLDER = "fbneo"

    val ARCADE_BOARDS = setOf(
        "atarisy1", "bubsys", "cchip", "coh1000c", "coh3002c", "decocass", "isgsm", "konamigx", "midssio",
        "model1io", "model1io2", "namcoc69", "namcoc70", "namcoc75", "namcoc76", "neogeo", "nmk004", "pgm",
        "skns", "system22", "systemy2", "ym2608",
    )

    fun filesFor(system: GameSystem, boards: Collection<String> = emptyList()): List<BiosFile> = when (system) {
        GameSystem.PS1 -> PS1
        GameSystem.PS2 -> PS2
        GameSystem.PCECD -> PCECD
        GameSystem.SEGACD -> SEGACD
        GameSystem.SATURN -> SATURN
        GameSystem.DC -> DREAMCAST
        GameSystem.NAOMI -> NAOMI
        GameSystem.NAOMI2 -> NAOMI2
        GameSystem.MSX -> MSX
        GameSystem.WIIU -> listOf(WIIU_KEYS)
        GameSystem.ARCADE -> boards.filter { it in ARCADE_BOARDS }.distinct().sorted().map(::arcade)
        else -> emptyList()
    }

    fun match(fileName: String, md5: String): BiosFile? {
        NAMED.firstOrNull { md5 in it.md5 }?.let { return it }
        val name = fileName.lowercase()
        PS2_NAME.matchEntire(name)?.let { return BiosFile("$PS2_FOLDER/scph${it.groupValues[1]}.${it.groupValues[2]}") }
        NAMED.firstOrNull { it.fileName.lowercase() == name }?.let { return it }
        // Key lists come as "keys.txt", "Wii U keys.txt", "wiiu_keys.txt" and the like.
        if (name.endsWith(".txt") && "key" in name) {
            return WIIU_KEYS
        }
        if (name.endsWith(".zip")) {
            val board = name.removeSuffix(".zip")
            if (board in ARCADE_BOARDS) {
                return arcade(board)
            }
        }
        return null
    }

    private fun arcade(board: String): BiosFile = BiosFile("$ARCADE_FOLDER/$board.zip")
}
