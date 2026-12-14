package com.sinjunyoung.omega.ui.home

import com.sinjunyoung.omega.home.HomeItem
import com.sinjunyoung.omega.library.RomEntry

sealed interface HomeTile {
    val key: String

    data class Game(val rom: String, val entry: RomEntry?) : HomeTile {
        override val key: String get() = HomeItem.Game.keyOf(rom)
    }

    data class Folder(val folder: HomeItem.Folder, val previews: List<RomEntry>) : HomeTile {
        override val key: String get() = folder.key
    }
}

fun HomeItem.toTile(roms: Map<String, RomEntry>): HomeTile = when (this) {
    is HomeItem.Game -> HomeTile.Game(rom, roms[rom])
    is HomeItem.Folder -> HomeTile.Folder(this, games.take(4).mapNotNull { roms[it] })
    is HomeItem.Collection -> HomeTile.Folder(HomeItem.Folder(kind.folderId, kind.id, emptyList()), emptyList())
    is HomeItem.CustomCollectionItem -> HomeTile.Folder(HomeItem.Folder(folderId, id, emptyList()), emptyList())
}
