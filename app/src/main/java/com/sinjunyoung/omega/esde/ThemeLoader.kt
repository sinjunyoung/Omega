package com.sinjunyoung.omega.esde

import org.w3c.dom.Element
import java.io.File

class ThemeLoader(
    private val capabilities: ThemeCapabilities,
    private val selection: ThemeSelection,
    private val homePath: File,
    private val warn: (String) -> Unit = {},
    /** Parsed files and file checks shared by the loads of one theme, so every system doesn't repeat them. */
    private val files: ThemeFiles? = null,
) {
    private val paths = ArrayList<File>()

    /** The files the last [load] read or looked for (a missing include too): what its result depends on. */
    val dependencies = LinkedHashSet<File>()
    private val views = LinkedHashMap<String, ThemeView>()
    private val variables = HashMap<String, String>()
    private var overrideVariant = ""
    private var variantTransitions: String? = null

    fun load(file: File, systemVariables: Map<String, String>, trigger: ThemeTrigger? = null): ThemeData {
        paths.clear()
        dependencies.clear()
        views.clear()
        variables.clear()
        variantTransitions = null
        overrideVariant = ""
        paths += file
        dependencies += file

        if (!isFile(file)) {
            throw error("File does not exist")
        }
        variables.putAll(systemVariables)

        val root = parse(file)
        if (root.nodeName != "theme") {
            throw error("Missing <theme> tag")
        }
        if (XmlNodes.child(root, "formatVersion") != null) {
            throw error("Unsupported <formatVersion> tag found")
        }

        if (trigger != null && selection.variant.isNotEmpty()) {
            capabilities.variants.firstOrNull { it.name == selection.variant }?.overrides?.get(trigger)?.let { overrideVariant = it.first }
        }

        parseVariables(root)
        parseColorSchemes(root)
        parseFontSizes(root)
        parseLanguages(root)
        parseIncludes(root)
        parseViews(root)
        if (XmlNodes.child(root, "feature") != null) {
            throw error("Unsupported <feature> tag found")
        }
        parseVariants(root)
        parseAspectRatios(root)

        return ThemeData(LinkedHashMap(views), HashMap(variables), variantTransitions)
    }

    private fun parse(file: File): Element = files?.document(file) ?: XmlNodes.parseOrThrow(file)

    private fun isFile(file: File): Boolean = files?.isFile(file.path) ?: file.isFile

    private fun error(message: String): ThemeException =
        ThemeException("${paths.joinToString(" -> ") { it.path }}: $message")

    private fun resolvePlaceholders(input: String): String {
        if (input.isEmpty()) {
            return input
        }
        val begin = input.indexOf("\${")
        if (begin < 0) {
            return input
        }
        val end = input.indexOf('}', begin)
        if (end < 0) {
            return input
        }
        val prefix = input.substring(0, begin)
        val name = input.substring(begin + 2, end)
        val suffix = resolvePlaceholders(input.substring(end + 1))
        return prefix + variables[name].orEmpty() + suffix
    }

    private fun resolveRelativePath(path: String, relativeTo: File): String {
        if (path.isEmpty()) {
            return path
        }
        val generic = path.replace('\\', '/')
        val base = if (relativeTo.isDirectory) relativeTo.path else relativeTo.parent.orEmpty()
        if (generic.length > 1 && generic[0] == '.' && generic[1] == '/') {
            return base + generic.substring(1)
        }
        if (generic.length > 1 && generic[0] == '~' && generic[1] == '/') {
            return homePath.path + generic.substring(1)
        }
        return generic
    }

    private fun names(attribute: String): List<String> =
        attribute.split(' ', '\t', '\r', '\n', ',').filter { it.isNotEmpty() }

    private fun parseIncludes(root: Element) {
        for (node in XmlNodes.children(root, "include")) {
            if (XmlNodes.child(root, "formatVersion") != null) {
                throw error("Unsupported <formatVersion> tag found")
            }
            val raw = XmlNodes.text(node)
            val relPath = resolvePlaceholders(raw)
            val path = File(resolveRelativePath(relPath, paths.last()))
            dependencies += path
            if (!isFile(path)) {
                if (relPath == raw) {
                    throw error("-> \"$relPath\" not found (resolved to \"${path.path}\")")
                }
                continue
            }
            // A file that includes itself, directly or through others, would recurse until the stack runs out.
            val normalized = path.normalize()
            if (paths.any { it.normalize() == normalized } || paths.size >= MAX_INCLUDE_DEPTH) {
                throw error("-> \"$relPath\" is included in a loop")
            }
            paths += path
            val theme = parse(path)
            if (theme.nodeName != "theme") {
                throw error("Missing <theme> tag")
            }
            parseTransitions(theme)
            parseVariables(theme)
            parseColorSchemes(theme)
            parseFontSizes(theme)
            parseLanguages(theme)
            parseIncludes(theme)
            parseViews(theme)
            if (XmlNodes.child(theme, "feature") != null) {
                throw error("Unsupported <feature> tag found")
            }
            parseVariants(theme)
            parseAspectRatios(theme)
            paths.removeAt(paths.lastIndex)
        }
    }

    private fun parseVariants(root: Element) {
        if (selection.variant.isEmpty()) {
            return
        }
        for (node in XmlNodes.children(root, "variant")) {
            if (!node.hasAttribute("name")) {
                throw error("<variant> tag missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in selection.variants) {
                    throw error("<variant> value \"$key\" is not defined in capabilities.xml")
                }
                val variant = overrideVariant.ifEmpty { selection.variant }
                if (variant == key || key == "all") {
                    parseTransitions(node)
                    parseVariables(node)
                    parseColorSchemes(node)
                    parseFontSizes(node)
                    parseLanguages(node)
                    parseIncludes(node)
                    parseViews(node)
                    parseAspectRatios(node)
                }
            }
        }
    }

    private fun parseColorSchemes(root: Element) {
        if (selection.colorScheme.isEmpty()) {
            return
        }
        for (node in XmlNodes.children(root, "colorScheme")) {
            if (!node.hasAttribute("name")) {
                throw error("<colorScheme> tag missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in selection.colorSchemes) {
                    throw error("<colorScheme> value \"$key\" is not defined in capabilities.xml")
                }
                if (selection.colorScheme == key) {
                    parseVariables(node)
                    parseIncludes(node)
                }
            }
        }
    }

    private fun parseFontSizes(root: Element) {
        if (selection.fontSize.isEmpty()) {
            return
        }
        for (node in XmlNodes.children(root, "fontSize")) {
            if (!node.hasAttribute("name")) {
                throw error("<fontSize> tag missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in selection.fontSizes) {
                    throw error("<fontSize> value \"$key\" is not defined in capabilities.xml")
                }
                if (selection.fontSize == key) {
                    parseVariables(node)
                    parseIncludes(node)
                }
            }
        }
    }

    private fun parseAspectRatios(root: Element) {
        if (selection.aspectRatio.isEmpty()) {
            return
        }
        for (node in XmlNodes.children(root, "aspectRatio")) {
            if (!node.hasAttribute("name")) {
                throw error("<aspectRatio> tag missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in capabilities.aspectRatios) {
                    throw error("<aspectRatio> value \"$key\" is not defined in capabilities.xml")
                }
                if (selection.aspectRatio == key) {
                    parseVariables(node)
                    parseColorSchemes(node)
                    parseFontSizes(node)
                    parseLanguages(node)
                    parseIncludes(node)
                    parseViews(node)
                }
            }
        }
    }

    private fun parseTransitions(root: Element) {
        val node = XmlNodes.child(root, "transitions") ?: return
        val value = XmlNodes.text(node)
        if (capabilities.transitions.none { it.name == value }) {
            throw error("<transitions> value \"$value\" is not matching any defined transitions")
        }
        variantTransitions = value
    }

    private fun parseLanguages(root: Element) {
        if (selection.language.isEmpty()) {
            return
        }
        for (node in XmlNodes.children(root, "language")) {
            if (!node.hasAttribute("name")) {
                throw error("<language> tag missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in selection.languages) {
                    throw error("<language> value \"$key\" is not defined in capabilities.xml")
                }
                if (selection.language == key) {
                    parseVariables(node)
                    parseIncludes(node)
                }
            }
        }
    }

    private fun parseVariables(root: Element) {
        for (node in XmlNodes.children(root, "variables")) {
            for (variable in XmlNodes.elements(node)) {
                val value = resolvePlaceholders(XmlNodes.text(variable))
                if (value.isNotEmpty()) {
                    variables[variable.nodeName] = value
                }
            }
        }
    }

    private fun parseViews(root: Element) {
        for (node in XmlNodes.children(root, "view")) {
            if (!node.hasAttribute("name")) {
                throw error("View missing \"name\" attribute")
            }
            for (key in names(node.getAttribute("name"))) {
                if (key !in EsdeSpec.views) {
                    throw error("Unsupported \"$key\" view style defined")
                }
                parseView(node, views.getOrPut(key) { ThemeView() })
            }
        }
    }

    private fun parseView(root: Element, view: ThemeView) {
        for (node in XmlNodes.elements(root)) {
            if (!node.hasAttribute("name")) {
                throw error("Element of type \"${node.nodeName}\" missing \"name\" attribute")
            }
            val types = EsdeSpec.elements[node.nodeName] ?: throw error("Unknown element type \"${node.nodeName}\"")
            for (name in names(node.getAttribute("name"))) {
                val key = "${node.nodeName}_$name"
                parseElement(node, types, view.elements.getOrPut(key) { ThemeElement(node.nodeName) })
            }
        }
    }

    private fun parseElement(root: Element, types: Map<String, PropertyType>, element: ThemeElement) {
        if (root.hasAttribute("extra")) {
            throw error("Unsupported \"extra\" attribute found for element of type \"${element.type}\"")
        }
        for (node in XmlNodes.elements(root)) {
            val property = node.nodeName
            val type = types[property] ?: throw error("Unknown property type \"$property\" for element of type \"${root.nodeName}\"")
            val raw = XmlNodes.text(node)
            val value = resolvePlaceholders(raw)
            if (value == "\b") {
                continue
            }
            if (value.isEmpty()) {
                throw error("Property \"$property\" for element \"${element.type}\" has no value defined")
            }

            var nodeName = property
            EsdeSpec.propertyAttributes[element.type]?.get(property)?.let { attribute ->
                if (!node.hasAttribute(attribute)) {
                    throw error("Unknown attribute for property \"$property\" (element \"${element.type}\")")
                }
                nodeName = "${attribute}_${node.getAttribute(attribute)}"
            }

            when (type) {
                PropertyType.NORMALIZED_PAIR -> {
                    val divider = value.indexOf(' ')
                    if (divider < 0) {
                        throw error("Invalid normalized pair value \"$value\" for property \"$property\"")
                    }
                    element.properties[property] = Vec2(atof(value.substring(0, divider)), atof(value.substring(divider)))
                }
                PropertyType.STRING -> element.properties[property] = value
                PropertyType.PATH -> {
                    val path = if (value.startsWith(":")) value else resolveRelativePath(value, paths.last())
                    if (value == raw && !value.startsWith(":") && !isFile(File(path))) {
                        warn("Couldn't find file \"$raw\" which resolves to \"$path\" (element type \"${element.type}\", name \"${root.getAttribute("name")}\", property \"$nodeName\")")
                    }
                    element.properties[nodeName] = path
                }
                PropertyType.COLOR -> element.properties[property] = EsdeColor(hexColor(value))
                PropertyType.UNSIGNED_INTEGER -> element.properties[property] = strtoul(value)
                PropertyType.FLOAT -> element.properties[property] = atof(value)
                PropertyType.BOOLEAN -> element.properties[property] = value.firstOrNull()?.let { it in "1tTyY" } ?: false
            }
        }
    }

    private fun hexColor(value: String): Long {
        if (value.length != 6 && value.length != 8) {
            throw error("Invalid color property \"$value\" (must be 6 or 8 characters in length)")
        }
        val parsed = leadingHex(value)
        return if (value.length == 6) (parsed shl 8) or 0xFF else parsed
    }

    companion object {
        private const val MAX_INCLUDE_DEPTH = 64

        fun atof(text: String): Float {
            val trimmed = text.trimStart()
            val match = Regex("^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?").find(trimmed) ?: return 0f
            return match.value.toFloatOrNull() ?: 0f
        }

        fun strtoul(text: String): Long {
            val trimmed = text.trim()
            return when {
                trimmed.startsWith("0x") || trimmed.startsWith("0X") -> leadingHex(trimmed.substring(2))
                trimmed.startsWith("0") && trimmed.length > 1 -> trimmed.drop(1).takeWhile { it in '0'..'7' }.toLongOrNull(8) ?: 0L
                else -> trimmed.takeWhile { it.isDigit() }.toLongOrNull() ?: 0L
            }
        }

        private fun leadingHex(text: String): Long {
            val digits = text.takeWhile { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
            // strtoul gives ULONG_MAX when the number doesn't fit (the low 32 bits all set)
            return if (digits.isEmpty()) 0L else (digits.toULongOrNull(16)?.toLong() ?: -1L) and 0xFFFFFFFFL
        }
    }
}
