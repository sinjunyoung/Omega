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

    private const val ARCADE_FOLDER = "fbneo"

    val ARCADE_BOARDS = setOf(
        "atarisy1", "bubsys", "cchip", "coh1000c", "coh3002c", "decocass", "isgsm", "konamigx", "midssio",
        "model1io", "model1io2", "namcoc69", "namcoc70", "namcoc75", "namcoc76", "neogeo", "nmk004", "pgm",
        "skns", "system22", "systemy2", "ym2608",
    )

    fun hasBios(system: GameSystem): Boolean = system == GameSystem.PS1 || system == GameSystem.ARCADE

    fun filesFor(system: GameSystem, boards: Collection<String> = emptyList()): List<BiosFile> = when (system) {
        GameSystem.PS1 -> PS1
        GameSystem.ARCADE -> boards.filter { it in ARCADE_BOARDS }.distinct().sorted().map(::arcade)
        else -> emptyList()
    }

    fun match(fileName: String, md5: String): BiosFile? {
        PS1.firstOrNull { md5 in it.md5 }?.let { return it }
        val name = fileName.lowercase()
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
