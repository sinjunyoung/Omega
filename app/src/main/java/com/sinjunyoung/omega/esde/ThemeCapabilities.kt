package com.sinjunyoung.omega.esde

import java.io.File

enum class ThemeTrigger { NO_VIDEOS, NO_MEDIA }

enum class TransitionAnimation { INSTANT, SLIDE, FADE }

data class ThemeVariant(
    val name: String,
    val labels: List<Pair<String, String>>,
    val selectable: Boolean,
    val overrides: Map<ThemeTrigger, Pair<String, List<String>>>,
)

data class ThemeColorScheme(val name: String, val labels: List<Pair<String, String>>)

data class ThemeTransitions(
    val name: String,
    val labels: List<Pair<String, String>>,
    val selectable: Boolean,
    val animations: Map<String, TransitionAnimation>,
)

data class ThemeCapabilities(
    val themeName: String,
    val valid: Boolean,
    val variants: List<ThemeVariant>,
    val colorSchemes: List<ThemeColorScheme>,
    val fontSizes: List<String>,
    val aspectRatios: List<String>,
    val languages: List<String>,
    val transitions: List<ThemeTransitions>,
    val suppressedTransitionProfiles: List<String>,
) {
    companion object {
        val Invalid = ThemeCapabilities("", false, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
    }
}

object ThemeCapabilitiesReader {
    fun read(themeDir: File): ThemeCapabilities {
        val file = File(themeDir, "capabilities.xml")
        if (!file.isFile) {
            return ThemeCapabilities.Invalid
        }
        val root = XmlNodes.parse(file)?.takeIf { it.nodeName == "themeCapabilities" }
            ?: return ThemeCapabilities.Invalid.copy(valid = true)

        val themeName = XmlNodes.child(root, "themeName")?.let(XmlNodes::text).orEmpty()

        val aspectRatiosTemp = XmlNodes.children(root, "aspectRatio").map(XmlNodes::text)
            .filter { value -> EsdeSpec.aspectRatios.any { it.first == value } }
            .distinct()
        val fontSizesTemp = XmlNodes.children(root, "fontSize").map(XmlNodes::text)
            .filter { it in EsdeSpec.fontSizes }
            .distinct()

        var hasTriggers = false
        val variants = mutableListOf<ThemeVariant>()
        for (node in XmlNodes.children(root, "variant")) {
            val name = node.getAttribute("name")
            val readName = if (name.isEmpty() || name == "all") "" else name
            val labels = labels(node, name)
            val selectable = XmlNodes.child(node, "selectable")?.let { !isFalse(XmlNodes.text(it)) } ?: true
            val overrides = mutableMapOf<ThemeTrigger, Pair<String, List<String>>>()
            for (overrideNode in XmlNodes.children(node, "override")) {
                var mediaTypes = XmlNodes.child(overrideNode, "mediaType")?.let { mediaTypeNode ->
                    val types = splitList(XmlNodes.text(mediaTypeNode))
                    if (types.all { it in EsdeSpec.mediaTypes }) types else emptyList()
                } ?: emptyList()
                val trigger = XmlNodes.child(overrideNode, "trigger")?.let(XmlNodes::text).orEmpty()
                if (trigger != "noVideos" && trigger != "noMedia") {
                    continue
                }
                val useVariant = XmlNodes.child(overrideNode, "useVariant")?.let(XmlNodes::text).orEmpty()
                if (useVariant.isEmpty()) {
                    continue
                }
                hasTriggers = true
                if (trigger == "noVideos") {
                    overrides[ThemeTrigger.NO_VIDEOS] = useVariant to emptyList()
                } else {
                    if (mediaTypes.isEmpty()) {
                        mediaTypes = listOf("miximage")
                    }
                    overrides[ThemeTrigger.NO_MEDIA] = useVariant to mediaTypes
                }
            }
            if (readName.isNotEmpty() && variants.none { it.name == readName }) {
                variants += ThemeVariant(readName, labels, selectable, overrides)
            }
        }

        val colorSchemes = mutableListOf<ThemeColorScheme>()
        for (node in XmlNodes.children(root, "colorScheme")) {
            val name = node.getAttribute("name")
            if (name.isNotEmpty() && colorSchemes.none { it.name == name }) {
                colorSchemes += ThemeColorScheme(name, labels(node, name))
            }
        }

        var languagesTemp = XmlNodes.children(root, "language").map(XmlNodes::text)
            .filter { it in EsdeSpec.languages }
            .distinct()
        if (languagesTemp.isNotEmpty() && "en_US" !in languagesTemp) {
            languagesTemp = emptyList()
        }

        val transitions = mutableListOf<ThemeTransitions>()
        for (node in XmlNodes.children(root, "transitions")) {
            val name = node.getAttribute("name")
            if (name.isEmpty() || name in EsdeSpec.transitionAnimations || transitions.any { it.name == name }) {
                continue
            }
            val selectable = XmlNodes.child(node, "selectable")?.let { !isFalse(XmlNodes.text(it)) } ?: true
            val animations = linkedMapOf<String, TransitionAnimation>()
            for (transition in EsdeSpec.transitions) {
                val value = XmlNodes.child(node, transition)?.let(XmlNodes::text) ?: continue
                if (value.isEmpty()) {
                    continue
                }
                animations[transition] = when (value) {
                    "slide" -> TransitionAnimation.SLIDE
                    "fade" -> TransitionAnimation.FADE
                    else -> TransitionAnimation.INSTANT
                }
            }
            if (animations.isEmpty()) {
                continue
            }
            if ("startupToSystem" !in animations) {
                animations["systemToSystem"]?.let { animations["startupToSystem"] = it }
            }
            if ("startupToGamelist" !in animations) {
                animations["gamelistToGamelist"]?.let { animations["startupToGamelist"] = it }
            }
            transitions += ThemeTransitions(name, labels(node, name, defaultLabel = false), selectable, animations)
        }

        val suppressed = XmlNodes.children(root, "suppressTransitionProfiles")
            .flatMap { XmlNodes.children(it, "entry") }
            .map(XmlNodes::text)
            .filter { it in EsdeSpec.transitionAnimations }
            .distinct()
            .sorted()

        val aspectRatios = if (aspectRatiosTemp.isEmpty()) {
            emptyList()
        } else {
            listOf("automatic") + EsdeSpec.aspectRatios.map { it.first }.filter { it in aspectRatiosTemp }
        }
        val languages = if (languagesTemp.isEmpty()) {
            emptyList()
        } else {
            listOf("automatic") + EsdeSpec.languages.filter { it in languagesTemp }
        }
        val fontSizes = EsdeSpec.fontSizes.filter { it in fontSizesTemp }

        val checkedVariants = if (hasTriggers) {
            variants.map { variant ->
                variant.copy(overrides = variant.overrides.filterValues { target -> variants.any { it.name == target.first } })
            }
        } else {
            variants
        }

        return ThemeCapabilities(
            themeName = themeName,
            valid = true,
            variants = checkedVariants,
            colorSchemes = colorSchemes,
            fontSizes = fontSizes,
            aspectRatios = aspectRatios,
            languages = languages,
            transitions = transitions,
            suppressedTransitionProfiles = suppressed,
        )
    }

    private fun labels(node: org.w3c.dom.Element, name: String, defaultLabel: Boolean = true): List<Pair<String, String>> {
        val tags = XmlNodes.children(node, "label")
        if (tags.isEmpty()) {
            return if (defaultLabel) listOf("en_US" to name) else emptyList()
        }
        val read = tags.map { tag ->
            val language = tag.getAttribute("language").let { if (it.isEmpty() || it !in EsdeSpec.languages) "en_US" else it }
            val value = XmlNodes.text(tag).ifEmpty { name }
            language to value
        }
        return EsdeSpec.languages.filter { it != "automatic" }.mapNotNull { language -> read.firstOrNull { it.first == language } }
    }

    private fun isFalse(value: String): Boolean = value.firstOrNull()?.let { it in "0fFnN" } ?: false

    private fun splitList(value: String): List<String> =
        value.split(',', ' ', '\t', '\r', '\n').filter { it.isNotEmpty() }
}
