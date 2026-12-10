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
        val info = if (code != null) {
            database.findByCode(rom.system, code)
        } else {
            probe.crc32?.let { database.findByCrc(rom.system, it) }
        }
        val source = if (code != null) "code=$code" else "crc=${probe.crc32?.let { "%08X".format(it) }}"
        Log.i(TAG, "${rom.file.name}: $source -> ${info?.displayTitle ?: "no match"}")
        return info
    }

    private companion object {
        const val TAG = "OmegaLibrary"
    }
}
