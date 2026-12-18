package com.sinjunyoung.omega.coresetting

import com.sinjunyoung.omega.core.NeoGeoBios
import com.sinjunyoung.omega.core.WiiController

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
        "azahar" to mapOf(
            CoreSetting.N3dsCpuClock to { value: String -> mapOf("citra_cpu_clock_percentage" to value) },
            CoreSetting.N3dsModel to { value: String ->
                mapOf("citra_is_new_3ds" to if (value == "old") "Old 3DS" else "New 3DS")
            },
            CoreSetting.N3dsAccurateMul to { value: String ->
                mapOf("citra_shaders_accurate_mul" to if (value == CoreSetting.OFF) "disabled" else "enabled")
            },
        ),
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
        "dolphin-wii" to mapOf(
            CoreSetting.WiiControllerSetting to { value: String ->
                val controller = WiiController.of(value) ?: WiiController.DEFAULT
                mapOf(WiiController.OPTION to controller.value, WiiController.PORT_DEVICE to controller.portDevice.toString())
            },
        ),
    )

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
