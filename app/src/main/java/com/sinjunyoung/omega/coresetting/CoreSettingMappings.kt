package com.sinjunyoung.omega.coresetting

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
