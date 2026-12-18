package com.sinjunyoung.omega.esde

import java.io.File

data class EsdeTheme(val directory: File, val capabilities: ThemeCapabilities) {
    val id: String get() = directory.name

    val displayName: String get() = capabilities.themeName.ifEmpty { directory.name }

    fun themeFile(themeFolder: String): File? {
        val system = File(directory, "$themeFolder/theme.xml")
        if (system.isFile) {
            return system
        }
        val fallback = File(directory, "theme.xml")
        return fallback.takeIf { it.isFile }
    }
}

object ThemeCatalog {
    const val FOLDER = "themes"

    fun scan(root: File): List<EsdeTheme> {
        val directories = root.listFiles { file -> file.isDirectory }.orEmpty()
        return directories
            .filter { it.name != "themes-list" && !it.name.startsWith(".") && !it.name.lowercase().endsWith("disabled") }
            .map { EsdeTheme(it, ThemeCapabilitiesReader.read(it)) }
            .filter { it.capabilities.valid }
            .sortedBy { it.id.uppercase() }
    }

    /** The chosen theme alone: reading every installed theme's capabilities first only slows the start. */
    fun find(root: File, id: String): EsdeTheme? {
        val directory = File(root, id)
        if (!directory.isDirectory) {
            return null
        }
        return EsdeTheme(directory, ThemeCapabilitiesReader.read(directory)).takeIf { it.capabilities.valid }
    }
}
