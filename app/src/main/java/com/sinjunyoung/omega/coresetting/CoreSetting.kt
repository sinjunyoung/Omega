package com.sinjunyoung.omega.coresetting

import android.content.Context
import androidx.annotation.StringRes
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.BiosCatalog
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.core.NeoGeoBios
import com.sinjunyoung.omega.core.WiiController
import com.sinjunyoung.omega.library.RomEntry
import java.io.File

enum class SettingGroup {
    Graphics,
    System,
    Controls,
}

class SettingChoice(val value: String, @StringRes val labelRes: Int = 0, val text: String? = null)

/** What a menu needs to list choices that depend on the device: installed cores and BIOS files. */
class SettingEnv(val context: Context, val system: GameSystem, val rom: RomEntry?, val cores: CoreChoices, val systemDir: File)

/** Where a setting would be shown: the platform, the core in use, and for a game, its arcade board. */
class SettingTarget(val system: GameSystem, val coreId: String?, val game: Boolean, val board: String? = null)

sealed class CoreSetting(
    val id: String,
    @StringRes val titleRes: Int,
    val group: SettingGroup,
    val systems: Set<GameSystem>,
    val default: String,
    val appliesLive: Boolean,
    val allowedInGlobal: Boolean = false,
) {
    protected open val fixedChoices: List<SettingChoice> get() = emptyList()

    open fun choices(env: SettingEnv?): List<SettingChoice> = fixedChoices

    open fun accepts(system: GameSystem?, value: String): Boolean = fixedChoices.any { it.value == value }

    open fun visible(target: SettingTarget): Boolean = CoreSettingMappings.supports(target.coreId, this)

    data object GbScreenColor : CoreSetting(
        id = "gb_screen_color",
        titleRes = R.string.core_setting_gb_screen_color,
        group = SettingGroup.Graphics,
        systems = setOf(GameSystem.GB),
        default = "greyscale",
        appliesLive = true,
    ) {
        override val fixedChoices: List<SettingChoice>
            get() = listOf(
                SettingChoice("greyscale", R.string.gb_screen_color_greyscale),
                SettingChoice("dmg", R.string.gb_screen_color_dmg),
                SettingChoice("pocket", R.string.gb_screen_color_pocket),
                SettingChoice("light", R.string.gb_screen_color_light),
            )
    }

    data object N3dsAccurateMul : CoreSetting(
        id = "n3ds_accurate_mul",
        titleRes = R.string.core_setting_accurate_mul,
        group = SettingGroup.Graphics,
        systems = setOf(GameSystem.N3DS),
        default = CoreSetting.ON,
        appliesLive = false,
    ) {
        override val fixedChoices: List<SettingChoice> get() = onOff
    }

    data object Core : CoreSetting(
        id = "core",
        titleRes = R.string.home_core_pick,
        group = SettingGroup.System,
        systems = GameSystem.entries.toSet(),
        default = CoreSetting.AUTO,
        appliesLive = false,
    ) {
        override fun choices(env: SettingEnv?): List<SettingChoice> {
            env ?: return emptyList()
            val automatic = env.cores.automatic(env.system, env.rom)
            val recommended = CoreRegistry.recommendedFor(env.system)
            return listOf(SettingChoice(AUTO, text = env.context.getString(R.string.core_automatic, automatic?.displayName.orEmpty()))) +
                CoreRegistry.coresFor(env.system).map { core ->
                    var label = core.displayName
                    if (core == recommended) {
                        label = env.context.getString(R.string.core_recommended, label)
                    }
                    if (!env.cores.isUsable(core, env.rom)) {
                        label = env.context.getString(R.string.core_needs_bios, label)
                    }
                    SettingChoice(core.id, text = label)
                }
        }

        override fun accepts(system: GameSystem?, value: String): Boolean =
            value == AUTO || (system != null && CoreRegistry.byId(system, value) != null)

        override fun visible(target: SettingTarget): Boolean = CoreRegistry.coresFor(target.system).size > 1
    }

    data object N3dsModel : CoreSetting(
        id = "n3ds_model",
        titleRes = R.string.core_setting_n3ds_model,
        group = SettingGroup.System,
        systems = setOf(GameSystem.N3DS),
        default = "new",
        appliesLive = false,
    ) {
        override val fixedChoices: List<SettingChoice>
            get() = listOf(
                SettingChoice("new", R.string.n3ds_model_new),
                SettingChoice("old", R.string.n3ds_model_old),
            )
    }

    data object N3dsCpuClock : CoreSetting(
        id = "n3ds_cpu_clock",
        titleRes = R.string.core_setting_cpu_clock,
        group = SettingGroup.System,
        systems = setOf(GameSystem.N3DS),
        default = "100",
        appliesLive = true,
    ) {
        override val fixedChoices: List<SettingChoice>
            get() = (25..400 step 25).map { SettingChoice(it.toString(), text = "$it%") }
    }

    data object Ps1Bios : CoreSetting(
        id = "ps1_bios",
        titleRes = R.string.bios_ps1,
        group = SettingGroup.System,
        systems = setOf(GameSystem.PS1),
        default = CoreSetting.AUTO,
        appliesLive = false,
    ) {
        override fun choices(env: SettingEnv?): List<SettingChoice> {
            val files = env?.let { present -> BiosCatalog.filesFor(GameSystem.PS1).filter { File(present.systemDir, it.path).isFile } }.orEmpty()
            return listOf(SettingChoice(AUTO, R.string.bios_auto)) + files.map { file ->
                val note = file.noteRes?.let { " · " + env?.context?.getString(it).orEmpty() }.orEmpty()
                SettingChoice(file.fileName, text = file.fileName + note)
            }
        }

        override fun accepts(system: GameSystem?, value: String): Boolean =
            value == AUTO || BiosCatalog.filesFor(GameSystem.PS1).any { it.fileName == value }

        override fun visible(target: SettingTarget): Boolean = true
    }

    data object NeoGeoBiosSetting : CoreSetting(
        id = "neogeo_bios",
        titleRes = R.string.bios_neogeo,
        group = SettingGroup.System,
        systems = setOf(GameSystem.ARCADE),
        default = NeoGeoBios.DEFAULT.value,
        appliesLive = false,
    ) {
        override val fixedChoices: List<SettingChoice>
            get() = NeoGeoBios.entries.map { SettingChoice(it.value, it.labelRes) }

        override fun visible(target: SettingTarget): Boolean =
            CoreSettingMappings.supports(target.coreId, this) && (!target.game || target.board == NeoGeoBios.BOARD)
    }

    data object AutoLoadState : CoreSetting(
        id = "auto_load_state",
        titleRes = R.string.home_auto_load_state,
        group = SettingGroup.System,
        systems = GameSystem.entries.toSet(),
        default = CoreSetting.OFF,
        appliesLive = true,
        allowedInGlobal = true,
    ) {
        override val fixedChoices: List<SettingChoice> get() = onOff

        override fun visible(target: SettingTarget): Boolean = true
    }

    data object WiiControllerSetting : CoreSetting(
        id = "wii_controller",
        titleRes = R.string.wii_controller_title,
        group = SettingGroup.Controls,
        systems = setOf(GameSystem.WII),
        default = WiiController.DEFAULT.value,
        appliesLive = false,
    ) {
        override val fixedChoices: List<SettingChoice>
            get() = WiiController.entries.map { SettingChoice(it.value, it.labelRes) }
    }

    companion object {
        const val AUTO = "auto"
        const val ON = "on"
        const val OFF = "off"

        internal val onOff: List<SettingChoice>
            get() = listOf(SettingChoice(ON, R.string.video_on), SettingChoice(OFF, R.string.video_off))

        val all: List<CoreSetting>
            get() = listOf(GbScreenColor, N3dsAccurateMul, Core, N3dsModel, N3dsCpuClock, Ps1Bios, NeoGeoBiosSetting, AutoLoadState, WiiControllerSetting)

        /** The settings a menu shows for [target]. */
        fun available(target: SettingTarget, group: SettingGroup? = null): List<CoreSetting> =
            all.filter { setting ->
                target.system in setting.systems && (group == null || setting.group == group) && setting.visible(target)
            }

        /** The settings that turn into options of [coreId] when a game starts. */
        fun applied(system: GameSystem, coreId: String?): List<CoreSetting> =
            all.filter { system in it.systems && CoreSettingMappings.supports(coreId, it) }
    }
}

data class CoreSettingValue(val setting: CoreSetting, val value: String, val choices: List<SettingChoice>)
