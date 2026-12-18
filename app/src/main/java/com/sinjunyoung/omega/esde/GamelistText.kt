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
    /** The release month and day, when known (a scraped date). */
    val month: Int? = null,
    val day: Int? = null,
    val emulator: String? = null,
    val altEmulator: String? = null,
    val customCollectionName: String? = null,
    val playCount: Int = 0,
    /** Milliseconds played. */
    val playTime: Long = 0L,
    /** Epoch milliseconds of the last launch; null when never played (or not known). */
    val lastPlayed: Long? = null,
)

enum class TimeAgo { SECONDS, MINUTES, HOURS, DAYS }

/** ES-DE's translated theme strings ("theme" context) that metadata values use. */
class MetadataLabels(
    val yes: String,
    val no: String,
    val unknown: String = "unknown",
    val never: String = "never",
    /** "%i minute(s)". */
    val minutes: (Int) -> String = { if (it == 1) "1 minute" else "$it minutes" },
    /** "%i hour(s)", with the number given as text so a fraction can go in it ("12.7 hours"). */
    val hours: (Int, String) -> String = { count, number -> if (count == 1) "$number hour" else "$number hours" },
    /** "%i day(s) ago" and the like. */
    val ago: (TimeAgo, Int) -> String = { unit, count ->
        val name = unit.name.lowercase().removeSuffix("s")
        if (count == 1) "1 $name ago" else "$count ${name}s ago"
    },
)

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
            "playcount" -> game.playCount.toString()
            "playtime" -> playTime(game.playTime / 1000L, labels)
            else -> null
        }
        if (metadata == "customCollectionNameGrouped" || metadata == "customCollectionNameGames") {
            return known.orEmpty()
        }
        if (!known.isNullOrEmpty()) {
            return known
        }
        if (metadata == "playtime") {
            return defaultValue ?: labels.unknown
        }
        return if (defaultValue != null && acceptsDefaultValue(metadata)) defaultValue else null
    }

    /**
     * FileData::getPlayTimeString, as Steam shows it: under 2 minutes is "1 minute", under 2 hours the minutes, then hours
     * with a tenth for every 6 minutes ("12.7 hours", "79 hours"). Null for no play time (ES-DE's "unknown").
     */
    fun playTime(seconds: Long, labels: MetadataLabels): String? {
        if (seconds <= 0L) {
            return null
        }
        val hours = (seconds / 3600).toInt()
        val minutes = ((seconds % 3600) / 60).toInt()
        return when {
            hours == 0 && minutes == 0 -> labels.minutes(1)
            hours < 2 -> labels.minutes(hours * 60 + minutes)
            minutes >= 6 -> labels.hours(hours, "$hours.${minutes / 6}")
            else -> labels.hours(hours, hours.toString())
        }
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

    /**
     * DateTimeComponent's relative display (lastplayed's default): days, else hours, else minutes, else seconds ago;
     * "never" (or the defaultValue) without a time.
     */
    fun relative(time: Long?, now: Long, labels: MetadataLabels, defaultValue: String?): String {
        if (time == null || time <= 0L) {
            return defaultValue ?: labels.never
        }
        val seconds = ((now - time) / 1000L).coerceAtLeast(0L)
        return when {
            seconds >= 86400 -> labels.ago(TimeAgo.DAYS, (seconds / 86400).toInt())
            seconds >= 3600 -> labels.ago(TimeAgo.HOURS, (seconds / 3600).toInt())
            seconds >= 60 -> labels.ago(TimeAgo.MINUTES, (seconds / 60).toInt())
            else -> labels.ago(TimeAgo.SECONDS, seconds.toInt())
        }
    }

    /** A lastplayed datetime: [relative] ("3 days ago") or in [format] in the device's time zone. */
    fun lastPlayed(time: Long?, displayRelative: Boolean, format: String, labels: MetadataLabels, defaultValue: String?): String =
        if (displayRelative) {
            this.relative(time, System.currentTimeMillis(), labels, defaultValue)
        } else {
            this.format(format, time, java.util.TimeZone.getDefault(), labels, defaultValue)
        }

    /** [format] for an epoch time in [zone]; "unknown" (or the defaultValue) without a time. */
    fun format(format: String, time: Long?, zone: java.util.TimeZone, labels: MetadataLabels, defaultValue: String?): String {
        if (time == null || time <= 0L) {
            return defaultValue ?: labels.unknown
        }
        val calendar = java.util.Calendar.getInstance(zone).apply { timeInMillis = time }
        return this.format(
            format, calendar.get(java.util.Calendar.YEAR), calendar.get(java.util.Calendar.MONTH) + 1, calendar.get(java.util.Calendar.DAY_OF_MONTH),
            calendar.get(java.util.Calendar.HOUR_OF_DAY), calendar.get(java.util.Calendar.MINUTE), calendar.get(java.util.Calendar.SECOND),
        )
    }

    fun format(format: String, year: Int, month: Int?, day: Int?, hour: Int? = null, minute: Int? = null, second: Int? = null): String {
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
                'H' -> builder.append((hour ?: 0).toString().padStart(2, '0'))
                'M' -> builder.append((minute ?: 0).toString().padStart(2, '0'))
                'S' -> builder.append((second ?: 0).toString().padStart(2, '0'))
                '%' -> builder.append('%')
                else -> builder.append('%').append(spec)
            }
            index += 2
        }
        return builder.toString()
    }
}
