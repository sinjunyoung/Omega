package com.sinjunyoung.omega.coresetting

import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem

enum class SettingGroup {
    Graphics,
    System,
}

class SettingChoice(val value: String, @StringRes val labelRes: Int)

sealed class CoreSetting(
    val id: String,
    @StringRes val titleRes: Int,
    val group: SettingGroup,
    val systems: Set<GameSystem>,
    val choices: List<SettingChoice>,
    val default: String,
    val appliesLive: Boolean,
) {
    fun choice(value: String?): SettingChoice? = choices.firstOrNull { it.value == value }

    data object GbScreenColor : CoreSetting(
        id = "gb_screen_color",
        titleRes = R.string.core_setting_gb_screen_color,
        group = SettingGroup.Graphics,
        systems = setOf(GameSystem.GB),
        choices = listOf(
            SettingChoice("greyscale", R.string.gb_screen_color_greyscale),
            SettingChoice("dmg", R.string.gb_screen_color_dmg),
            SettingChoice("pocket", R.string.gb_screen_color_pocket),
            SettingChoice("light", R.string.gb_screen_color_light),
        ),
        default = "greyscale",
        appliesLive = true,
    )

    companion object {
        val all: List<CoreSetting> get() = listOf(GbScreenColor)

        fun available(system: GameSystem, coreId: String?, group: SettingGroup? = null): List<CoreSetting> =
            all.filter { setting ->
                system in setting.systems &&
                    (group == null || setting.group == group) &&
                    CoreSettingMappings.supports(coreId, setting)
            }
    }
}

data class CoreSettingValue(val setting: CoreSetting, val value: String)
