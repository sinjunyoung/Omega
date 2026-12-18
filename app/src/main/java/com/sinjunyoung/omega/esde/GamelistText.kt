package com.sinjunyoung.omega.esde

data class GameMeta(
    val name: String,
    val fileName: String,
    val fileStem: String,
    val systemName: String,
    val systemFullName: String,
    val sourceSystemName: String,
    val sourceSystemFullName: String,
    val favorite: Boolean = false,
    val description: String? = null,
    val developer: String? = null,
    val publisher: String? = null,
    val genre: String? = null,
    val players: String? = null,
    val year: Int? = null,
    val emulator: String? = null,
    val altEmulator: String? = null,
    val customCollectionName: String? = null,
)

class MetadataLabels(val yes: String, val no: String)

object GamelistText {
    val textMetadata = setOf(
        "name", "description", "rating", "developer", "publisher", "genre", "players", "favorite", "completed", "kidgame", "broken",
        "manual", "playcount", "controller", "altemulator", "emulator", "physicalName", "physicalNameExtension", "systemName",
        "systemFullname", "sourceSystemName", "sourceSystemFullname", "customCollectionNameGrouped", "customCollectionNameGames", "playtime",
    )

    private val defaultValueMetadata = setOf(
        "developer", "publisher", "genre", "players", "playtime", "systemName", "systemFullname", "sourceSystemName", "sourceSystemFullname",
    )

    val systemMetadata = setOf("systemName", "systemFullname", "sourceSystemName", "sourceSystemFullname", "customCollectionNameGames")

    fun acceptsDefaultValue(metadata: String): Boolean = metadata in defaultValueMetadata

    fun value(metadata: String, game: GameMeta, labels: MetadataLabels, defaultValue: String? = null): String? {
        val known: String? = when (metadata) {
            "name" -> game.name
            "description" -> game.description
            "developer" -> game.developer
            "publisher" -> game.publisher
            "genre" -> game.genre
            "players" -> game.players
            "favorite" -> if (game.favorite) labels.yes else labels.no
            "altemulator" -> game.altEmulator
            "emulator" -> game.emulator
            "physicalName" -> game.fileStem
            "physicalNameExtension" -> game.fileName
            "systemName" -> game.systemName
            "systemFullname" -> game.systemFullName
            "sourceSystemName" -> game.sourceSystemName
            "sourceSystemFullname" -> game.sourceSystemFullName
            "customCollectionNameGrouped" -> ""
            "customCollectionNameGames" -> game.customCollectionName.orEmpty()
            else -> null
        }
        if (metadata == "customCollectionNameGrouped" || metadata == "customCollectionNameGames") {
            return known.orEmpty()
        }
        if (!known.isNullOrEmpty()) {
            return known
        }
        return if (defaultValue != null && acceptsDefaultValue(metadata)) defaultValue else null
    }

    fun withSystemSuffix(value: String, sourceSystemName: String, letterCase: LetterCase): String {
        val name = when (letterCase) {
            LetterCase.LOWERCASE -> sourceSystemName.lowercase()
            LetterCase.CAPITALIZE -> applyLetterCase(sourceSystemName, LetterCase.CAPITALIZE)
            LetterCase.NONE, LetterCase.UNDEFINED -> sourceSystemName
            LetterCase.UPPERCASE -> sourceSystemName.uppercase()
        }
        return "$value [$name]"
    }

    fun listEntry(
        name: String,
        favorite: Boolean,
        favoritesSystem: Boolean,
        indicators: Indicators,
        letterCase: LetterCase,
        favoriteChar: String,
    ): String {
        val decorated = when {
            indicators == Indicators.NONE -> name
            favorite && !favoritesSystem -> if (indicators == Indicators.ASCII) "* $name" else "$favoriteChar  $name"
            else -> name
        }
        return applyLetterCase(decorated, letterCase)
    }

    fun gamelistInfo(games: Int, favorites: Int, favoritesSystem: Boolean, controllerChar: String, favoriteChar: String): String {
        val builder = StringBuilder().append(controllerChar).append(' ').append(games)
        if (!favoritesSystem) {
            builder.append("  ").append(favoriteChar).append(' ').append(favorites)
        }
        return builder.toString()
    }
}

object DateText {
    private val monthsShort = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    fun format(format: String, year: Int, month: Int?, day: Int?): String {
        if (month == null || day == null) {
            return year.toString()
        }
        val builder = StringBuilder()
        var index = 0
        while (index < format.length) {
            val char = format[index]
            if (char != '%' || index == format.length - 1) {
                builder.append(char)
                index++
                continue
            }
            when (val spec = format[index + 1]) {
                'Y' -> builder.append(year)
                'y' -> builder.append((year % 100).toString().padStart(2, '0'))
                'm' -> builder.append(month.toString().padStart(2, '0'))
                'd' -> builder.append(day.toString().padStart(2, '0'))
                'e' -> builder.append(day.toString().padStart(2, ' '))
                'b', 'h' -> builder.append(monthsShort[month - 1])
                'B' -> builder.append(months[month - 1])
                'H', 'M', 'S' -> builder.append("00")
                '%' -> builder.append('%')
                else -> builder.append('%').append(spec)
            }
            index += 2
        }
        return builder.toString()
    }
}
