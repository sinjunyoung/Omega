package com.sinjunyoung.omega.gamedb

data class GameInfo(
    val id: Long,
    val name: String,
    val title: String,
    val titleKo: String?,
    val region: String?,
    val thumb: String?,
) {
    val koreanTitle: String? get() = titleKo?.takeIf { Hangul.contains(it) }

    val englishTitle: String get() = Titles.pretty(title)
}

object Hangul {
    private val pattern = Regex("[가-힣]")

    fun contains(text: String?): Boolean = text != null && pattern.containsMatchIn(text)
}

object Titles {
    private val article = Regex("^(.*?), (The|A|An)( - .*)?$")

    fun pretty(title: String): String {
        val match = article.matchEntire(title) ?: return title
        val (head, word, rest) = match.destructured
        return "$word $head$rest"
    }
}
