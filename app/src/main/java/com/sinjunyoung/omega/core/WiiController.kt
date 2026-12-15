package com.sinjunyoung.omega.core

import android.content.Context
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.SettingScope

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

class WiiControllerChoices(context: Context) {
    private val preferences = context.getSharedPreferences("omega_wii_controller", Context.MODE_PRIVATE)

    fun own(scope: SettingScope): WiiController? = WiiController.of(preferences.getString(scope.storageKey, null))

    fun set(scope: SettingScope, controller: WiiController?) {
        preferences.edit().apply {
            if (controller == null) remove(scope.storageKey) else putString(scope.storageKey, controller.value)
        }.apply()
    }

    fun inherited(scope: SettingScope): WiiController = when (scope) {
        is SettingScope.Game -> own(SettingScope.Platform(scope.system)) ?: WiiController.DEFAULT
        else -> WiiController.DEFAULT
    }

    fun resolve(scope: SettingScope): WiiController = own(scope) ?: inherited(scope)

    fun options(rom: RomEntry): Map<String, String> =
        if (rom.system == GameSystem.WII) {
            resolve(SettingScope.Game(rom.system, rom.key)).let {
                mapOf(WiiController.OPTION to it.value, WiiController.PORT_DEVICE to it.portDevice.toString())
            }
        } else {
            emptyMap()
        }
}
