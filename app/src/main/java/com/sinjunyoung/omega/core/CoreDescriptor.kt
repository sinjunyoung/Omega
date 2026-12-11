package com.sinjunyoung.omega.core

enum class Region { JAPAN, AMERICA, EUROPE }

data class CoreDescriptor(
    val id: String,
    val displayName: String,
    val system: GameSystem,
    val source: CoreSource,
    val requiredSystemFiles: List<String> = emptyList(),
    val regionalSystemFiles: Map<Region, String> = emptyMap(),
)
