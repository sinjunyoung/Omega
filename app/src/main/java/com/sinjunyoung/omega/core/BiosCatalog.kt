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

    private val NAMED = PS1 + SEGACD + SATURN + DREAMCAST + NAOMI + NAOMI2

    private const val ARCADE_FOLDER = "fbneo"

    val ARCADE_BOARDS = setOf(
        "atarisy1", "bubsys", "cchip", "coh1000c", "coh3002c", "decocass", "isgsm", "konamigx", "midssio",
        "model1io", "model1io2", "namcoc69", "namcoc70", "namcoc75", "namcoc76", "neogeo", "nmk004", "pgm",
        "skns", "system22", "systemy2", "ym2608",
    )

    fun filesFor(system: GameSystem, boards: Collection<String> = emptyList()): List<BiosFile> = when (system) {
        GameSystem.PS1 -> PS1
        GameSystem.SEGACD -> SEGACD
        GameSystem.SATURN -> SATURN
        GameSystem.DC -> DREAMCAST
        GameSystem.NAOMI -> NAOMI
        GameSystem.NAOMI2 -> NAOMI2
        GameSystem.ARCADE -> boards.filter { it in ARCADE_BOARDS }.distinct().sorted().map(::arcade)
        else -> emptyList()
    }

    fun match(fileName: String, md5: String): BiosFile? {
        NAMED.firstOrNull { md5 in it.md5 }?.let { return it }
        val name = fileName.lowercase()
        NAMED.firstOrNull { it.fileName.lowercase() == name }?.let { return it }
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
