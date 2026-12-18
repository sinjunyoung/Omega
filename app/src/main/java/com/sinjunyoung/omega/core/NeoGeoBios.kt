package com.sinjunyoung.omega.core

import com.sinjunyoung.omega.R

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
