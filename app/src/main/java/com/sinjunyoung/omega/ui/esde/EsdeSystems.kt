package com.sinjunyoung.omega.ui.esde

import android.content.Context
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.esde.EsdeTheme
import com.sinjunyoung.omega.esde.SystemKind
import com.sinjunyoung.omega.home.GameMarks
import com.sinjunyoung.omega.library.RomEntry
import java.io.File
import java.text.Collator

/** A system as ES-DE sees it: a game system or a collection, with its games in display order. */
class EsdeSystem(
    val id: String,
    val kind: SystemKind,
    val name: String,
    val fullName: String,
    val themeFolder: String,
    val gameSystem: GameSystem?,
    val games: List<RomEntry>,
    val favorites: Int,
    val customCollectionName: String? = null,
    val autoFavorites: Boolean = false,
) {
    val isCollection: Boolean get() = kind != SystemKind.GAMES
}

object EsdeSystems {
    const val ALL = "all"
    const val FAVORITES = "favorites"
    const val RECENT = "recent"

    /**
     * Game systems in GameSystem order, then custom collections, then the automatic collections, which is where ES-DE puts them.
     * Custom collections are not grouped under one "collections" system: each one gets its own entry and its theme folder is
     * the collection name when the theme has that folder, else custom-collections. Empty systems and collections are left out.
     */
    fun build(context: Context, theme: EsdeTheme?, roms: Map<String, RomEntry>, marks: GameMarks): List<EsdeSystem> {
        val collator = Collator.getInstance()
        val favorites = marks.favorites.toSet()
        val byName: Comparator<RomEntry> = compareBy(collator) { entry: RomEntry -> entry.displayTitle }
        val favoritesFirst: Comparator<RomEntry> = compareBy<RomEntry> { it.key !in favorites }.then(byName)
        fun favoriteCount(games: List<RomEntry>): Int = games.count { it.key in favorites }

        val systems = ArrayList<EsdeSystem>()
        val bySystem = roms.values.groupBy { it.system }
        for (system in GameSystem.entries) {
            val games = bySystem[system]?.sortedWith(favoritesFirst) ?: continue
            val folder = EsdeSystemNames.folder(system)
            systems += EsdeSystem(
                id = "system:${system.name}",
                kind = SystemKind.GAMES,
                name = folder,
                fullName = context.getString(system.nameRes),
                themeFolder = folder,
                gameSystem = system,
                games = games,
                favorites = favoriteCount(games),
            )
        }
        if (systems.isEmpty()) {
            return systems
        }

        for (collection in marks.collections) {
            val games = collection.games.mapNotNull { roms[it] }
            if (games.isEmpty()) {
                continue
            }
            val folder = collection.name.lowercase()
            val themeFolder = if (theme != null && File(theme.directory, "$folder/theme.xml").isFile) folder else "custom-collections"
            systems += EsdeSystem(
                id = "custom:${collection.id}",
                kind = SystemKind.CUSTOM_COLLECTION,
                name = collection.name,
                fullName = collection.name,
                themeFolder = themeFolder,
                gameSystem = null,
                games = games,
                favorites = favoriteCount(games),
                customCollectionName = collection.name,
            )
        }

        val all = roms.values.sortedWith(favoritesFirst)
        systems += EsdeSystem("auto:$ALL", SystemKind.AUTO_COLLECTION, ALL, context.getString(R.string.home_all), "auto-allgames", null, all, favoriteCount(all))
        val favoriteGames = marks.favorites.mapNotNull { roms[it] }
        if (favoriteGames.isNotEmpty()) {
            systems += EsdeSystem(
                "auto:$FAVORITES", SystemKind.AUTO_COLLECTION, FAVORITES, context.getString(R.string.home_favorites), "auto-favorites", null,
                favoriteGames, favoriteGames.size, autoFavorites = true,
            )
        }
        val recent = marks.history.mapNotNull { roms[it] }
        if (recent.isNotEmpty()) {
            systems += EsdeSystem("auto:$RECENT", SystemKind.AUTO_COLLECTION, RECENT, context.getString(R.string.home_history), "auto-lastplayed", null, recent, favoriteCount(recent))
        }
        return systems
    }
}
