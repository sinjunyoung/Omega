package com.sinjunyoung.omni.core

data class CoreDescriptor(
    val id: String,
    val displayName: String,
    val system: GameSystem,
    val source: CoreSource,
)
