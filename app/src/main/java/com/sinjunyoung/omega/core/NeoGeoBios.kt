package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.library.RomEntry

enum class NeoGeoBios(val value: String, val labelRes: Int) {
    UNIBIOS("UNIBIOS", R.string.neogeo_bios_unibios),
    MVS_EUR("MVS_EUR", R.string.neogeo_bios_mvs_eur),
    MVS_USA("MVS_USA", R.string.neogeo_bios_mvs_usa),
    MVS_JAP("MVS_JAP", R.string.neogeo_bios_mvs_jap),
    AES_EUR("AES_EUR", R.string.neogeo_bios_aes_eur),
    AES_JAP("AES_JAP", R.string.neogeo_bios_aes_jap),
    DIPSWITCH("DIPSWITCH", R.string.neogeo_bios_dipswitch),
    ;

    companion object {
        const val BOARD = "neogeo"
        const val OPTION = "fbneo-neogeo-mode"
        val DEFAULT = UNIBIOS

        fun of(value: String?): NeoGeoBios? = entries.firstOrNull { it.value == value }
    }
}

class NeoGeoBiosChoices(context: Context) {
    private val preferences = context.getSharedPreferences("omega_bios", Context.MODE_PRIVATE)

    fun systemChoice(): NeoGeoBios = NeoGeoBios.of(preferences.getString(SYSTEM_KEY, null)) ?: NeoGeoBios.DEFAULT

    fun setSystemChoice(bios: NeoGeoBios) {
        preferences.edit().putString(SYSTEM_KEY, bios.value).apply()
    }

    fun gameChoice(rom: RomEntry): NeoGeoBios? = NeoGeoBios.of(preferences.getString(gameKey(rom.key), null))

    fun setGameChoice(rom: RomEntry, bios: NeoGeoBios?) {
        preferences.edit().apply {
            if (bios == null) remove(gameKey(rom.key)) else putString(gameKey(rom.key), bios.value)
        }.apply()
    }

    fun resolve(rom: RomEntry): NeoGeoBios = gameChoice(rom) ?: systemChoice()

    fun options(rom: RomEntry): Map<String, String> =
        if (rom.system == GameSystem.ARCADE) mapOf(NeoGeoBios.OPTION to resolve(rom).value) else emptyMap()

    private fun gameKey(rom: String): String = "neogeo_game_$rom"

    private companion object {
        const val SYSTEM_KEY = "neogeo_system"
    }
}
