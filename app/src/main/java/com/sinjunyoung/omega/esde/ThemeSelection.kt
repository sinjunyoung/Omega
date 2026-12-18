package com.sinjunyoung.omega.esde

import kotlin.math.abs

data class ThemeChoices(
    val variant: String = "",
    val colorScheme: String = "",
    val fontSize: String = "",
    val aspectRatio: String = "automatic",
    val language: String = "automatic",
    val transitions: String = "automatic",
)

data class ThemeSelection(
    val variants: List<String>,
    val variant: String,
    val colorSchemes: List<String>,
    val colorScheme: String,
    val fontSizes: List<String>,
    val fontSize: String,
    val aspectRatio: String,
    val aspectRatioMatch: Boolean,
    val languages: List<String>,
    val language: String,
) {
    fun withVariant(name: String): ThemeSelection = copy(variant = name)

    companion object {
        fun resolve(capabilities: ThemeCapabilities, choices: ThemeChoices, screenAspectRatio: Float, locale: String): ThemeSelection {
            val variantNames = capabilities.variants.map { it.name }
            val variant = when {
                variantNames.isEmpty() -> ""
                choices.variant in variantNames -> choices.variant
                else -> variantNames.first()
            }
            val variants = if (variantNames.isEmpty()) emptyList() else variantNames + "all"

            val colorSchemes = capabilities.colorSchemes.map { it.name }
            val colorScheme = when {
                colorSchemes.isEmpty() -> ""
                choices.colorScheme in colorSchemes -> choices.colorScheme
                else -> colorSchemes.first()
            }

            val fontSizes = capabilities.fontSizes
            val fontSize = when {
                fontSizes.isEmpty() -> ""
                choices.fontSize in fontSizes -> choices.fontSize
                else -> fontSizes.first()
            }

            var aspectRatio = ""
            var match = false
            if (capabilities.aspectRatios.isNotEmpty()) {
                aspectRatio = if (choices.aspectRatio in capabilities.aspectRatios) choices.aspectRatio else capabilities.aspectRatios.first()
                if (aspectRatio == "automatic") {
                    aspectRatio = "16:9"
                    var diff = abs(EsdeSpec.aspectRatioValues.getValue("16:9") - screenAspectRatio)
                    for (candidate in capabilities.aspectRatios) {
                        val value = EsdeSpec.aspectRatioValues[candidate] ?: continue
                        val newDiff = abs(value - screenAspectRatio)
                        if (newDiff < 0.01f) {
                            match = true
                        }
                        if (newDiff < diff) {
                            diff = newDiff
                            aspectRatio = candidate
                        }
                    }
                }
            }

            var language = ""
            if (capabilities.languages.isNotEmpty()) {
                val setting = if (choices.language == "automatic") locale else choices.language
                language = when {
                    setting in capabilities.languages -> setting
                    else -> capabilities.languages.firstOrNull { it.take(2) == setting.take(2) } ?: "en_US"
                }
            }

            return ThemeSelection(
                variants = variants,
                variant = variant,
                colorSchemes = colorSchemes,
                colorScheme = colorScheme,
                fontSizes = fontSizes,
                fontSize = fontSize,
                aspectRatio = aspectRatio,
                aspectRatioMatch = match,
                languages = capabilities.languages,
                language = language,
            )
        }
    }
}
