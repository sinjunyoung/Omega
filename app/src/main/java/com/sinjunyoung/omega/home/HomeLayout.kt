package com.sinjunyoung.omega.home

import java.text.Collator

data class RomRef(val name: String, val system: String)

data class HomeLayout(val items: List<HomeItem> = emptyList()) {
    fun allGames(): List<String> = items.flatMap {
        when (it) {
            is HomeItem.Game -> listOf(it.rom)
            is HomeItem.Folder -> it.games
            is HomeItem.Collection, is HomeItem.CustomCollectionItem -> emptyList()
        }
    }

    fun folder(id: String): HomeItem.Folder? = items.firstOrNull { it is HomeItem.Folder && it.id == id } as HomeItem.Folder?

    fun folderOf(rom: String): HomeItem.Folder? =
        items.firstOrNull { it is HomeItem.Folder && rom in it.games } as HomeItem.Folder?

    fun sync(
        available: List<RomRef>,
        autoFolders: Boolean,
        folderName: (String) -> String,
        newId: () -> String,
    ): HomeLayout {
        val names = available.map { it.name }.toSet()
        var result = HomeLayout(
            items.mapNotNull { item ->
                when (item) {
                    is HomeItem.Game -> item.takeIf { it.rom in names }
                    is HomeItem.Folder -> item.copy(games = item.games.filter { it in names })
                    is HomeItem.Collection, is HomeItem.CustomCollectionItem -> item
                }
            },
        ).normalized().withCollections()

        val known = result.allGames().toSet()
        for (rom in available.filter { it.name !in known }) {
            result = if (autoFolders) result.addToSystemFolder(rom, folderName(rom.system), newId) else result.append(rom.name)
        }
        return result
    }

    fun move(key: String, targetIndex: Int): HomeLayout {
        val from = items.indexOfFirst { it.key == key }
        if (from < 0) {
            return this
        }
        val list = items.toMutableList()
        val item = list.removeAt(from)
        list.add(targetIndex.coerceIn(0, list.size), item)
        return HomeLayout(list)
    }

    fun merge(draggedRom: String, targetRom: String, folderName: String, id: String): HomeLayout {
        if (draggedRom == targetRom) {
            return this
        }
        val detached = detach(draggedRom)
        val targetIndex = detached.items.indexOfFirst { it is HomeItem.Game && it.rom == targetRom }
        if (targetIndex < 0) {
            return this
        }
        val list = detached.items.toMutableList()
        list[targetIndex] = HomeItem.Folder(id, folderName, listOf(targetRom, draggedRom))
        return HomeLayout(list).normalized()
    }

    fun addToFolder(rom: String, folderId: String): HomeLayout {
        if (folder(folderId)?.games?.contains(rom) == true) {
            return this
        }
        val detached = detach(rom)
        return HomeLayout(
            detached.items.map { item ->
                if (item is HomeItem.Folder && item.id == folderId) item.copy(games = item.games + rom) else item
            },
        ).normalized()
    }

    fun newFolderWith(rom: String, name: String, id: String): HomeLayout {
        val source = folderOf(rom)
        val index = items.indexOfFirst { it.key == HomeItem.Game.keyOf(rom) || it.key == source?.key }
        val detached = detach(rom)
        val list = detached.items.toMutableList()
        val position = if (index < 0) list.size else index.coerceAtMost(list.size)
        list.add(position, HomeItem.Folder(id, name, listOf(rom)))
        return HomeLayout(list)
    }

    fun removeFromFolder(rom: String): HomeLayout {
        val source = folderOf(rom) ?: return this
        val index = items.indexOf(source)
        val remaining = source.games - rom
        val list = items.toMutableList()
        if (remaining.size == 1 && source.system == null) {
            list[index] = HomeItem.Game(remaining.single())
        } else {
            list[index] = source.copy(games = remaining)
        }
        list.add(index + 1, HomeItem.Game(rom))
        return HomeLayout(list).normalized()
    }

    fun reorderInFolder(folderId: String, rom: String, targetIndex: Int): HomeLayout = HomeLayout(
        items.map { item ->
            if (item is HomeItem.Folder && item.id == folderId && rom in item.games) {
                val games = item.games.toMutableList()
                games.remove(rom)
                games.add(targetIndex.coerceIn(0, games.size), rom)
                item.copy(games = games)
            } else {
                item
            }
        },
    )

    fun rename(folderId: String, name: String): HomeLayout = HomeLayout(
        items.map { if (it is HomeItem.Folder && it.id == folderId) it.copy(name = name, system = null) else it },
    )

    fun ungroup(folderId: String): HomeLayout = HomeLayout(
        items.flatMap { item ->
            if (item is HomeItem.Folder && item.id == folderId) item.games.map { HomeItem.Game(it) } else listOf(item)
        },
    )

    fun remove(rom: String): HomeLayout = detach(rom).normalized()

    fun groupBySystem(available: List<RomRef>, folderName: (String) -> String): HomeLayout {
        val order = allGames()
        val bySystem = available
            .sortedBy { order.indexOf(it.name).let { index -> if (index < 0) Int.MAX_VALUE else index } }
            .groupBy { it.system }
        val folders = bySystem.map { (system, roms) -> HomeItem.Folder("system-$system", folderName(system), roms.map { it.name }, system) }
            .sortedWith(compareBy(collator) { it.name })
        return HomeLayout(leadingCollections() + customCollections() + folders + HomeItem.Collection(CollectionKind.ALL)).normalized()
    }

    fun sortedByName(): HomeLayout {
        val collections = leadingCollections() + customCollections()
        val folders = items.filterIsInstance<HomeItem.Folder>().sortedWith(compareBy(collator) { it.name })
        val games = items.filterIsInstance<HomeItem.Game>()
        return HomeLayout(collections + folders + HomeItem.Collection(CollectionKind.ALL) + games)
    }

    fun withCollections(): HomeLayout {
        val list = items.toMutableList()
        for (kind in CollectionKind.entries) {
            if (list.none { it is HomeItem.Collection && it.kind == kind }) {
                val position = if (kind == CollectionKind.ALL) {
                    list.indexOfLast { it is HomeItem.Folder || it is HomeItem.Collection || it is HomeItem.CustomCollectionItem } + 1
                } else {
                    kind.ordinal.coerceAtMost(list.size)
                }
                list.add(position, HomeItem.Collection(kind))
            }
        }
        return HomeLayout(list)
    }

    fun withCustomCollections(ids: List<String>): HomeLayout {
        val list = items.filter { it !is HomeItem.CustomCollectionItem || it.id in ids }.toMutableList()
        for (id in ids) {
            if (list.none { it is HomeItem.CustomCollectionItem && it.id == id }) {
                val position = list.indexOfLast { (it is HomeItem.Collection && it.kind != CollectionKind.ALL) || it is HomeItem.CustomCollectionItem } + 1
                list.add(position, HomeItem.CustomCollectionItem(id))
            }
        }
        return HomeLayout(list)
    }

    private fun leadingCollections(): List<HomeItem.Collection> =
        CollectionKind.entries.filter { it != CollectionKind.ALL }.map { HomeItem.Collection(it) }

    private fun customCollections(): List<HomeItem.CustomCollectionItem> = items.filterIsInstance<HomeItem.CustomCollectionItem>()

    private fun append(rom: String): HomeLayout = HomeLayout(items + HomeItem.Game(rom))

    private fun addToSystemFolder(rom: RomRef, name: String, newId: () -> String): HomeLayout {
        val existing = items.firstOrNull { it is HomeItem.Folder && it.system == rom.system } as HomeItem.Folder?
        if (existing != null) {
            return HomeLayout(items.map { if (it === existing) existing.copy(games = existing.games + rom.name) else it })
        }
        val folder = HomeItem.Folder(newId(), name, listOf(rom.name), rom.system)
        val isSystemFolder = { item: HomeItem -> item is HomeItem.Folder && item.system != null }
        val before = items.indexOfLast { isSystemFolder(it) && collator.compare((it as HomeItem.Folder).name, name) < 0 }
        val position = when {
            before >= 0 -> before + 1
            items.any(isSystemFolder) -> items.indexOfFirst(isSystemFolder)
            else -> items.indexOfFirst { it is HomeItem.Collection && it.kind == CollectionKind.ALL }
                .takeIf { it >= 0 } ?: (items.indexOfLast { it !is HomeItem.Game } + 1)
        }
        val list = items.toMutableList()
        list.add(position, folder)
        return HomeLayout(list)
    }

    private fun detach(rom: String): HomeLayout = HomeLayout(
        items.mapNotNull { item ->
            when (item) {
                is HomeItem.Game -> item.takeIf { it.rom != rom }
                is HomeItem.Folder -> {
                    if (rom !in item.games) {
                        item
                    } else {
                        val remaining = item.games - rom
                        if (remaining.size == 1 && item.system == null) HomeItem.Game(remaining.single()) else item.copy(games = remaining)
                    }
                }
                is HomeItem.Collection, is HomeItem.CustomCollectionItem -> item
            }
        },
    )

    private fun normalized(): HomeLayout = HomeLayout(
        items.filter { it !is HomeItem.Folder || it.games.isNotEmpty() },
    )

    private companion object {
        val collator: Collator = Collator.getInstance()
    }
}
