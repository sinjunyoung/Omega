package com.sinjunyoung.omega.ui.esde

import android.content.Context
import android.util.LruCache
import com.sinjunyoung.omega.AppPaths
import com.sinjunyoung.omega.core.CoreChoices
import com.sinjunyoung.omega.core.CoreRegistry
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.esde.GameMeta
import com.sinjunyoung.omega.esde.MetadataLabels
import com.sinjunyoung.omega.esde.TimeAgo
import com.sinjunyoung.omega.gamedb.GameDatabase
import com.sinjunyoung.omega.gamedb.GameDetails
import com.sinjunyoung.omega.home.HomeController
import com.sinjunyoung.omega.library.LocalVideos
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.scraper.ScrapedMediaKind
import java.io.File

/** What ES-DE reads from gamelist.xml and the media folders, taken from Omega's own data instead. */
class EsdeGameData(private val context: Context, private val controller: HomeController) {
    private val coreChoices = CoreChoices(context, AppPaths(context))
    private val coreSettings = CoreSettingsStore(context)
    private val details = LruCache<Long, GameDetails>(256)

    /** The box art the home screen shows (the user's own, then the scraped cover); ES-DE's cover image type uses it. */
    fun boxart(entry: RomEntry): File? {
        controller.boxartFor(entry)?.takeIf { it.isFile }?.let { return it }
        val thumbnail = controller.thumbnailFor(entry)?.takeIf { it.isFile }
        val icon = controller.iconFor(entry)?.takeIf { it.isFile }
        return if (entry.prefersIcon) icon ?: thumbnail else thumbnail ?: icon
    }

    /** The game's own video, from a video folder beside it (copied from a share first), else the scraped one; off the main thread. */
    fun video(entry: RomEntry): File? = LocalVideos.find(entry)?.takeIf { it.isFile } ?: controller.scrapedMedia(entry, ScrapedMediaKind.VIDEO)

    /**
     * The first of [types] Omega has media for, as ES-DE's setGameImage walks them; null when none. The scraped media are
     * ES-DE's own folders (covers, 3dboxes, screenshots, titlescreens, marquees); a 3D box falls back to the box art, as
     * Omega gave it before there were scraped ones.
     */
    fun media(types: List<String>, entry: RomEntry): String? {
        for (type in types) {
            when (type) {
                "cover" -> boxart(entry)?.let { return it.path }
                "3dbox" -> (controller.scrapedMedia(entry, ScrapedMediaKind.BOX3D) ?: boxart(entry))?.let { return it.path }
                "none" -> return null
                else -> ScrapedMediaKind.ofImageType(type)?.let { kind -> controller.scrapedMedia(entry, kind) }?.let { return it.path }
            }
        }
        return null
    }

    fun altEmulator(entry: RomEntry): String? {
        val id = coreSettings.own(SettingScope.Game(entry.system, entry.key), CoreSetting.Core) ?: return null
        return CoreRegistry.byId(entry.system, id)?.displayName
    }

    fun canLaunch(entry: RomEntry): Boolean = CoreRegistry.coresFor(entry.system).any { coreChoices.isUsable(it, entry) }

    fun shortName(entry: RomEntry): String = context.getString(entry.system.shortNameRes)

    fun meta(system: EsdeSystem, entry: RomEntry, favorite: Boolean): GameMeta {
        val info = entry.info?.let { info ->
            synchronized(details) { details.get(info.id) } ?: runCatching { GameDatabase.get(context).details(info.id) }.getOrNull()?.also {
                synchronized(details) { details.put(info.id, it) }
            }
        }
        val play = controller.plays[entry.key]
        val scraped = controller.scraped(entry)
        val year = info?.year ?: scraped?.year
        // The month and day only from a scraped date of the same year: the game database has the year alone.
        val dated = scraped?.takeIf { it.year == year }
        return GameMeta(
            name = entry.displayTitle,
            fileName = entry.file.name,
            fileStem = entry.file.nameWithoutExtension,
            systemName = system.name,
            systemFullName = system.fullName,
            sourceSystemName = EsdeSystemNames.folder(entry.system),
            sourceSystemFullName = context.getString(entry.system.nameRes),
            favorite = favorite,
            description = scraped?.description,
            developer = info?.developers?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: scraped?.developer,
            publisher = info?.publishers?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: scraped?.publisher,
            // ScreenScraper's genres come in Korean where it has them.
            genre = scraped?.genre ?: info?.genres?.takeIf { it.isNotEmpty() }?.joinToString(", "),
            players = scraped?.players,
            year = year,
            month = dated?.month,
            day = dated?.day,
            emulator = coreChoices.resolve(entry)?.displayName,
            altEmulator = altEmulator(entry),
            customCollectionName = system.customCollectionName,
            playCount = play?.playCount ?: 0,
            playTime = play?.playTime ?: 0L,
            lastPlayed = play?.lastPlayedTime,
        )
    }
}

/** ES-DE's metadata strings from Omega's resources. */
fun esdeLabels(context: Context): MetadataLabels {
    val resources = context.resources
    return MetadataLabels(
        yes = resources.getString(R.string.esde_yes),
        no = resources.getString(R.string.esde_no),
        unknown = resources.getString(R.string.esde_unknown),
        never = resources.getString(R.string.esde_never),
        minutes = { resources.getQuantityString(R.plurals.esde_minutes, it, it) },
        hours = { count, number -> resources.getQuantityString(R.plurals.esde_hours, count, number) },
        ago = { unit, count ->
            val id = when (unit) {
                TimeAgo.SECONDS -> R.plurals.esde_seconds_ago
                TimeAgo.MINUTES -> R.plurals.esde_minutes_ago
                TimeAgo.HOURS -> R.plurals.esde_hours_ago
                TimeAgo.DAYS -> R.plurals.esde_days_ago
            }
            resources.getQuantityString(id, count, count)
        },
    )
}
