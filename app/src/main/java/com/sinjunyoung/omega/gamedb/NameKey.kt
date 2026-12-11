package com.sinjunyoung.omega.gamedb

import java.text.Normalizer

object NameKey {
    private val tags = Regex("\\s*[\\(\\[\\{][^\\)\\]\\}]*[\\)\\]\\}]")
    private val article = Regex("\\bthe\\b")
    private val invalid = Regex("[^a-z0-9가-힣]")
    private val combining = Regex("\\p{Mn}+")
    private val regionTags = mapOf(
        "j" to "Japan", "japan" to "Japan", "jp" to "Japan",
        "u" to "USA", "usa" to "USA", "us" to "USA",
        "e" to "Europe", "europe" to "Europe", "eu" to "Europe",
        "k" to "Korea", "korea" to "Korea", "kr" to "Korea",
        "w" to "World", "world" to "World",
    )

    fun of(text: String): String {
        var value = Normalizer.normalize(text, Normalizer.Form.NFKD)
        value = Normalizer.normalize(combining.replace(value, ""), Normalizer.Form.NFC).lowercase()
        value = tags.replace(value, " ")
        value = value.replace("&", " and ")
        value = article.replace(value, " ")
        return invalid.replace(value, "")
    }

    private val romanNumerals = listOf("i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii", "xiii", "xiv", "xv")
    private val word = Regex("[A-Za-z0-9]+")
    private val leadingArticle = Regex("^\\s*(der|die|das|la|le|les|el|los|il|a|an)\\s+(.+)$", RegexOption.IGNORE_CASE)

    fun variants(text: String): List<String> {
        val base = tags.replace(text, " ")
        val toRoman = word.replace(base) { match ->
            match.value.toIntOrNull()?.takeIf { it in 1..romanNumerals.size }?.let { romanNumerals[it - 1].uppercase() } ?: match.value
        }
        val toDigits = word.replace(base) { match ->
            val index = romanNumerals.indexOf(match.value.lowercase())
            if (index >= 1 && match.value.all { it.isUpperCase() }) (index + 1).toString() else match.value
        }
        val moved = leadingArticle.find(base)?.let { of("${it.groupValues[2]} ${it.groupValues[1]}") }
        return listOfNotNull(of(base), of(toRoman), of(toDigits), moved).distinct()
    }

    fun mainTitles(text: String): List<String> {
        val base = tags.replace(text, " ")
        val parts = base.split(Regex("\\s+-\\s+|:\\s+"))
        if (parts.size < 2) {
            return emptyList()
        }
        return (parts.size - 1 downTo 1).map { of(parts.take(it).joinToString(" ")) }.distinct()
    }

    fun idKey(value: String): String {
        val cleaned = value.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
        return if (cleaned.startsWith("GM") && cleaned.length > 8) cleaned.substring(2) else cleaned
    }

    fun regionHint(fileName: String): String? =
        Regex("[\\(\\[]([^\\)\\]]+)[\\)\\]]").findAll(fileName)
            .flatMap { it.groupValues[1].split(',').asSequence() }
            .mapNotNull { regionTags[it.trim().lowercase()] }
            .firstOrNull()
}
