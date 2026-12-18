package com.sinjunyoung.omega.core

import com.sinjunyoung.omega.R

enum class WiiController(val value: String, val portDevice: Int, val labelRes: Int, val hintRes: Int) {
    CLASSIC_PRO("classic_pro", 1281, R.string.wii_controller_classic_pro, R.string.wii_controller_classic_pro_hint),
    NUNCHUK("nunchuk", 769, R.string.wii_controller_nunchuk, R.string.wii_controller_nunchuk_hint),
    SIDEWAYS("sideways", 513, R.string.wii_controller_sideways, R.string.wii_controller_sideways_hint),
    UPRIGHT("upright", 1, R.string.wii_controller_upright, R.string.wii_controller_upright_hint),
    ;

    companion object {
        const val OPTION = "dolphin_wiimote_default_device"
        const val PORT_DEVICE = "omega_port_device"
        val DEFAULT = CLASSIC_PRO

        fun of(value: String?): WiiController? = entries.firstOrNull { it.value == value }
    }
}
