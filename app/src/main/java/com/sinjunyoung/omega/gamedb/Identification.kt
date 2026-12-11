package com.sinjunyoung.omega.gamedb

enum class MatchKind { CODE, HEADER, EMBEDDED, NAME, SIMILAR_NAME }

data class Identification(
    val code: String? = null,
    val info: GameInfo? = null,
    val match: MatchKind? = null,
    val embeddedTitle: String? = null,
    val hasIcon: Boolean = false,
)
