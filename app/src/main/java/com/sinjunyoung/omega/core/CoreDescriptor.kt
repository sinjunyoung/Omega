package com.sinjunyoung.omega.core

data class CoreDescriptor(
    val id: String,
    val displayName: String,
    val system: GameSystem,
    val source: CoreSource,
    val requiredSystemFiles: List<String> = emptyList(),
)
