package com.sinjunyoung.omega.gamedb

data class GameInfo(
    val title: String,
    val localTitle: String?,
    val region: String?,
) {
    val displayTitle: String
        get() = localTitle?.takeIf { HANGUL.containsMatchIn(it) } ?: title

    private companion object {
        val HANGUL = Regex("[가-힣]")
    }
}
