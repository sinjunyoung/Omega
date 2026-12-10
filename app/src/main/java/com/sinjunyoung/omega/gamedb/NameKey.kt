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
