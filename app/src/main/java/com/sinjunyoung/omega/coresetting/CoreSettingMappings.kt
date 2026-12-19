package com.sinjunyoung.omega.coresetting

import com.sinjunyoung.omega.core.NeoGeoBios
import com.sinjunyoung.omega.core.WiiController

private val azaharMappings: Map<CoreSetting, (String) -> Map<String, String>> = mapOf(
    CoreSetting.N3dsCpuClock to { value: String -> mapOf("citra_cpu_clock_percentage" to value) },
    CoreSetting.N3dsModel to { value: String ->
        mapOf("citra_is_new_3ds" to if (value == "old") "Old 3DS" else "New 3DS")
    },
    CoreSetting.N3dsAccurateMul to { value: String ->
        mapOf("citra_shaders_accurate_mul" to if (value == CoreSetting.OFF) "disabled" else "enabled")
    },
    CoreSetting.N3dsMicInput to { value: String -> mapOf("citra_input_type" to value) },
)

// dolphin_dsp_hle: enabled = HLE, disabled = LLE (libretro/dolphin Options.cpp)
private val dolphinSoundMappings: Map<CoreSetting, (String) -> Map<String, String>> = mapOf(
    CoreSetting.GcDspMethod to { value: String -> mapOf("dolphin_dsp_hle" to if (value == "lle") "disabled" else "enabled") },
    CoreSetting.GcDspJit to { value: String -> mapOf("dolphin_dsp_jit" to if (value == CoreSetting.OFF) "disabled" else "enabled") },
)

private val flycastSoundMappings: Map<CoreSetting, (String) -> Map<String, String>> = mapOf(
    CoreSetting.DcSoundDsp to { value: String -> mapOf("reicast_enable_dsp" to if (value == CoreSetting.OFF) "disabled" else "enabled") },
)

object CoreSettingMappings {
    private val mappings: Map<String, Map<CoreSetting, (String) -> Map<String, String>>> = mapOf(
        "sameboy-gb" to mapOf(
            CoreSetting.GbScreenColor to { value: String ->
                mapOf(
                    "sameboy_mono_palette" to when (value) {
                        "dmg" -> "lime"
                        "pocket" -> "olive"
                        "light" -> "teal"
                        else -> "greyscale"
                    },
                )
            },
        ),
        "gambatte-gb" to mapOf(
            CoreSetting.GbScreenColor to { value: String ->
                when (value) {
                    "dmg" -> gambattePalette("GB - DMG")
                    "pocket" -> gambattePalette("GB - Pocket")
                    "light" -> gambattePalette("GB - Light")
                    else -> mapOf("gambatte_gb_colorization" to "disabled")
                }
            },
        ),
        "azahar" to azaharMappings,
        // Azahar RF keeps Azahar's libretro option names and values
        "azahar-rf" to azaharMappings,
        "fbneo" to mapOf(
            CoreSetting.NeoGeoBiosSetting to { value: String -> mapOf(NeoGeoBios.OPTION to value) },
        ),
        "hakux" to mapOf(
            CoreSetting.XboxAccuracy to { value: String -> mapOf("hakux_accuracy_level" to value) },
            CoreSetting.XboxFramePace to { value: String ->
                mapOf(
                    "hakux_frame_pace" to when (value) {
                        CoreSetting.ON -> "2"
                        "lowest" -> "1"
                        else -> "disabled"
                    },
                )
            },
            CoreSetting.XboxAudioProcessing to { value: String -> mapOf("hakux_audio_processing" to value) },
            CoreSetting.XboxLanguage to { value: String -> mapOf("hakux_language" to value) },
            CoreSetting.XboxRegion to { value: String -> mapOf("hakux_video_region" to value) },
        ),
        "xenia" to mapOf(
            // The console's language (xenia_user_language); Xenia names Traditional Chinese TChinese
            CoreSetting.XboxLanguage to { value: String ->
                mapOf("xenia_user_language" to if (value == "chinese") "TChinese" else value.replaceFirstChar(Char::uppercaseChar))
            },
        ),
        "armsx3" to mapOf(
            CoreSetting.Ps3Language to { value: String -> mapOf("rpcs3_language" to value) },
            CoreSetting.Ps3ConfirmButton to { value: String -> mapOf("rpcs3_enter_button" to value) },
        ),
        "vita3k" to mapOf(
            CoreSetting.VitaMemoryMapping to { value: String -> mapOf("vita3k_memory_mapping" to value) },
            CoreSetting.VitaHighAccuracy to { value: String -> mapOf("vita3k_high_accuracy" to enabled(value == CoreSetting.ON)) },
            // The core's option turns the sync off
            CoreSetting.VitaSurfaceSync to { value: String -> mapOf("vita3k_disable_surface_sync" to enabled(value == CoreSetting.OFF)) },
            CoreSetting.VitaAnisotropic to { value: String -> mapOf("vita3k_anisotropic_filtering" to value) },
            CoreSetting.VitaFpsHack to { value: String -> mapOf("vita3k_fps_hack" to enabled(value == CoreSetting.ON)) },
            CoreSetting.VitaLanguage to { value: String -> mapOf("vita3k_sys_lang" to value) },
            CoreSetting.VitaConfirmButton to { value: String -> mapOf("vita3k_sys_button" to value) },
            CoreSetting.VitaPstvMode to { value: String -> mapOf("vita3k_pstv_mode" to enabled(value == CoreSetting.ON)) },
        ),
        "dolphin-gc" to dolphinSoundMappings,
        "dolphin-wii" to dolphinSoundMappings + mapOf(
            CoreSetting.WiiControllerSetting to { value: String ->
                val controller = WiiController.of(value) ?: WiiController.DEFAULT
                mapOf(WiiController.OPTION to controller.value, WiiController.PORT_DEVICE to controller.portDevice.toString())
            },
        ),
        "flycast" to flycastSoundMappings,
        "flycast-naomi" to flycastSoundMappings,
        "flycast-naomi2" to flycastSoundMappings,
    )

    private fun enabled(on: Boolean): String = if (on) "enabled" else "disabled"

    private fun gambattePalette(palette: String): Map<String, String> = mapOf(
        "gambatte_gb_colorization" to "internal",
        "gambatte_gb_internal_palette" to palette,
    )

    fun supports(coreId: String?, setting: CoreSetting): Boolean =
        if (coreId == null) {
            mappings.values.any { setting in it }
        } else {
            mappings[coreId]?.containsKey(setting) == true
        }

    fun options(coreId: String?, setting: CoreSetting, value: String): Map<String, String> =
        coreId?.let { mappings[it]?.get(setting) }?.invoke(value).orEmpty()
}
