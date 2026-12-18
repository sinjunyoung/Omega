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

data class GameDetails(val year: Int?, val developers: List<String>, val publishers: List<String>, val genres: List<String>)

object Hangul {
    private val pattern = Regex("[가-힣]")

    fun contains(text: String?): Boolean = text != null && pattern.containsMatchIn(text)
}

object Titles {
    private val article = Regex("^(.*?), (The|A|An)( - .*)?$")
    private val tags = Regex("""\s*[(\[{][^)\]}]*[)\]}]""")
    private val hackSuffix = Regex("""\s+(Trainer Menu|Trainer Intro|Intro|Trainer|Cracktro)\s+by\s+.*$""")

    fun base(name: String): String = name.replace(tags, "").replace(hackSuffix, "").trim()

    fun pretty(title: String): String {
        val match = article.matchEntire(title) ?: return title
        val (head, word, rest) = match.destructured
        return "$word $head$rest"
    }
}
