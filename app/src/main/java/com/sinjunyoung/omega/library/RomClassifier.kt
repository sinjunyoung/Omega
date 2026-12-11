package com.sinjunyoung.omega.library

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.gamedb.ArcadeKind
import com.sinjunyoung.omega.probe.CartridgeHeaders
import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.ZipEntrySource
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

object RomClassifier {
    private val discExtensions = setOf("cue", "iso", "pbp", "m3u", "chd")
    private val cartridgeExtensions = GameSystem.entries.flatMap { it.extensions }.toSet()

    private val arcadeExtensions = setOf("zip", "7z")

    val candidateExtensions: Set<String> = cartridgeExtensions + discExtensions + arcadeExtensions + setOf("bin")

    @Volatile
    var arcade: ((String) -> ArcadeKind?)? = null

    data class Result(val system: GameSystem, val archiveEntry: String?)

    fun isCandidate(file: File): Boolean = file.extension.lowercase() in candidateExtensions

    fun classify(file: File): Result? = try {
        val extension = file.extension.lowercase()
        val arcadeKind = if (extension in arcadeExtensions) arcade?.invoke(file.nameWithoutExtension) else null
        when {
            arcadeKind == ArcadeKind.BIOS -> null
            arcadeKind == ArcadeKind.GAME -> Result(GameSystem.ARCADE, null)
            extension == "7z" -> null
            extension == "zip" -> zip(file)
            extension == "bin" -> if (genesisFile(file)) Result(GameSystem.GENESIS, null) else null
            extension in discExtensions -> DiscProbe.probe(file)?.let { Result(it.system, null) }
            else -> GameSystem.fromExtension(extension)?.let { Result(it, null) }
        }
    } catch (e: Exception) {
        null
    }

    private fun zip(file: File): Result? = ZipFile(file).use { zip ->
        zip.entries().asSequence()
            .filter { !it.isDirectory }
            .mapNotNull { entry ->
                val extension = entry.name.substringAfterLast('/').substringAfterLast('.', "").lowercase()
                when {
                    extension == "bin" -> entry.name.takeIf { genesisEntry(file, it) }?.let { Result(GameSystem.GENESIS, it) }
                    else -> GameSystem.fromExtension(extension)?.takeIf { it != GameSystem.PSP && it != GameSystem.N3DS }?.let { Result(it, entry.name) }
                }
            }
            .firstOrNull()
    }

    private fun genesisFile(file: File): Boolean = RandomAccessFile(file, "r").use { handle ->
        if (handle.length() < 0x200) {
            return@use false
        }
        val header = ByteArray(0x200)
        handle.readFully(header)
        CartridgeHeaders.isGenesis(header)
    }

    private fun genesisEntry(file: File, name: String): Boolean =
        ZipEntrySource(file, name).use { CartridgeHeaders.isGenesis(it.read(0, 0x200)) }
}
