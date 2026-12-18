package com.sinjunyoung.omega.core

enum class Region { JAPAN, AMERICA, EUROPE }

data class CoreDescriptor(
    val id: String,
    val displayName: String,
    val system: GameSystem,
    val source: CoreSource,
    val requiredSystemFiles: List<String> = emptyList(),
    val regionalSystemFiles: Map<Region, String> = emptyMap(),
    val extensions: Set<String>? = null,
    val saveFolder: String? = null,
    /** Disc descriptions the core cannot open (from its libretro core info), so a game in one goes to another core of the system. */
    val unsupported: Set<String> = emptySet(),
) {
    fun supports(extension: String): Boolean =
        (extensions == null || extension.lowercase() in extensions) && extension.lowercase() !in unsupported
}
