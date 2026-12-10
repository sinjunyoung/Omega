package com.sinjunyoung.omega.gamedb

import android.util.Log
import com.sinjunyoung.omega.library.RomEntry

class RomIdentifier(private val database: GameDatabase) {
    fun identify(rom: RomEntry): GameInfo? {
        val probe = try {
            RomProbe.read(rom)
        } catch (e: Exception) {
            Log.w(TAG, "Cannot read ${rom.file.name}: ${e.message}")
            return null
        }
        val code = HeaderCodes.codeFor(rom.system, probe.header)
        val info = database.find(rom.system, code, probe.crc32)
        val crcText = probe.crc32?.let { "%08X".format(it) }
        Log.i(TAG, "${rom.file.name}: code=$code crc=$crcText -> ${info?.displayTitle ?: "no match"}")
        return info
    }

    private companion object {
        const val TAG = "OmegaLibrary"
    }
}
