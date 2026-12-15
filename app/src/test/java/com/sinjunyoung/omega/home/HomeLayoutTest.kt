package com.sinjunyoung.omega.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    private var nextId = 0
    private val newId = { "id${nextId++}" }
    private val name = { system: String -> system }

    private fun games(vararg names: String) = HomeLayout(names.map { HomeItem.Game(it) })

    private val collections = CollectionKind.entries.map { HomeItem.Collection(it) }

    private fun HomeLayout.content() = items.filter { it !is HomeItem.Collection }

    @Test
    fun syncAppendsNewRomsWithoutAutoFolders() {
        val layout = HomeLayout().sync(listOf(RomRef("a.gba", "GBA"), RomRef("b.gb", "GB")), false, name, newId)
        assertEquals(collections + listOf(HomeItem.Game("a.gba"), HomeItem.Game("b.gb")), layout.items)
    }

    @Test
    fun syncPutsNewRomsIntoSystemFolders() {
        val layout = HomeLayout().sync(
            listOf(RomRef("a.gba", "GBA"), RomRef("b.gb", "GB"), RomRef("c.gba", "GBA")),
            true,
            name,
            newId,
        )
        val content = layout.content()
        assertEquals(2, content.size)
        assertEquals(listOf("b.gb"), (content[0] as HomeItem.Folder).games)
        val gba = content[1] as HomeItem.Folder
        assertEquals("GBA", gba.name)
        assertEquals(listOf("a.gba", "c.gba"), gba.games)
    }

    @Test
    fun syncKeepsRenamedSystemFolderOutOfAutoMatching() {
        val start = HomeLayout().sync(listOf(RomRef("a.gba", "GBA")), true, name, newId)
        val renamed = start.rename((start.content()[0] as HomeItem.Folder).id, "My games")
        val layout = renamed.sync(listOf(RomRef("a.gba", "GBA"), RomRef("b.gba", "GBA")), true, name, newId).content()
        assertEquals(2, layout.size)
        assertEquals("My games", (layout[0] as HomeItem.Folder).name)
        assertEquals(listOf("b.gba"), (layout[1] as HomeItem.Folder).games)
    }

    @Test
    fun syncRemovesMissingRomsAndKeepsFolders() {
        val layout = games("a", "b", "c").merge("b", "a", "F", "f").sync(
            listOf(RomRef("a", "GBA"), RomRef("c", "GBA")),
            false,
            name,
            newId,
        )
        assertEquals(listOf("a"), (layout.content()[0] as HomeItem.Folder).games)
        assertEquals(HomeItem.Game("c"), layout.content()[1])
    }

    @Test
    fun syncDropsFoldersThatBecomeEmpty() {
        val layout = games("a", "b", "c").merge("b", "a", "F", "f").sync(
            listOf(RomRef("c", "GBA")),
            false,
            name,
            newId,
        )
        assertEquals(listOf(HomeItem.Game("c")), layout.content())
    }

    @Test
    fun mergeCreatesFolderAtTargetPosition() {
        val layout = games("a", "b", "c").merge("c", "a", "New", "f")
        assertEquals(2, layout.items.size)
        val folder = layout.items[0] as HomeItem.Folder
        assertEquals(listOf("a", "c"), folder.games)
        assertEquals(HomeItem.Game("b"), layout.items[1])
    }

    @Test
    fun moveReordersRootItems() {
        val layout = games("a", "b", "c").move(HomeItem.Game.keyOf("a"), 2)
        assertEquals(listOf("b", "c", "a"), layout.allGames())
    }

    @Test
    fun addToFolderMovesGameFromRootOrOtherFolder() {
        val start = games("a", "b", "c", "d").merge("b", "a", "F1", "f1").merge("d", "c", "F2", "f2")
        val layout = start.addToFolder("a", "f2")
        assertEquals(HomeItem.Game("b"), layout.items[0])
        assertEquals(listOf("c", "d", "a"), (layout.items[1] as HomeItem.Folder).games)
    }

    @Test
    fun removeFromFolderPlacesGameAfterFolder() {
        val withThree = games("a", "b", "c", "x").merge("b", "a", "F", "f").addToFolder("c", "f")
        val result = withThree.removeFromFolder("b")
        assertEquals(listOf("a", "c"), (result.items[0] as HomeItem.Folder).games)
        assertEquals(HomeItem.Game("b"), result.items[1])
    }

    @Test
    fun removingSecondToLastGameDissolvesUserFolder() {
        val layout = games("a", "b").merge("b", "a", "F", "f").removeFromFolder("b")
        assertEquals(listOf(HomeItem.Game("a"), HomeItem.Game("b")), layout.items)
    }

    @Test
    fun ungroupExpandsGamesInPlace() {
        val layout = games("x", "a", "b", "y").merge("b", "a", "F", "f").ungroup("f")
        assertEquals(listOf("x", "a", "b", "y"), layout.items.map { (it as HomeItem.Game).rom })
    }

    @Test
    fun groupBySystemBuildsOneFolderPerSystemKeepingOrder() {
        val roms = listOf(RomRef("a", "GBA"), RomRef("b", "GB"), RomRef("c", "GBA"))
        val layout = games("c", "b", "a").groupBySystem(roms, name)
        assertEquals(collections.take(2), layout.items.take(2))
        assertEquals(HomeItem.Collection(CollectionKind.ALL), layout.items.last())
        assertEquals(listOf("GB", "GBA"), layout.content().map { (it as HomeItem.Folder).name })
        assertEquals(listOf("c", "a"), (layout.content()[1] as HomeItem.Folder).games)
    }

    @Test
    fun newSystemFoldersAreInsertedAlphabetically() {
        val start = HomeLayout().sync(listOf(RomRef("a", "SFC"), RomRef("b", "FC")), true, name, newId)
        val moved = start.move(start.content()[1].key, 0)
        val layout = moved.sync(listOf(RomRef("a", "SFC"), RomRef("b", "FC"), RomRef("c", "GBA")), true, name, newId)
        assertEquals(listOf("SFC", "FC", "GBA"), layout.items.filterIsInstance<HomeItem.Folder>().map { it.name })
    }

    @Test
    fun collectionsSurviveMovesAndSync() {
        val start = HomeLayout().sync(listOf(RomRef("a", "FC")), true, name, newId)
        val moved = start.move(HomeItem.Collection(CollectionKind.HISTORY).key, 2)
        val layout = moved.sync(listOf(RomRef("a", "FC")), true, name, newId)
        assertEquals(HomeItem.Collection(CollectionKind.HISTORY), layout.items[2])
        assertEquals(4, layout.items.size)
    }

    @Test
    fun newFolderWithTakesGameOutOfRoot() {
        val layout = games("a", "b").newFolderWith("b", "New", "f")
        assertEquals(HomeItem.Game("a"), layout.items[0])
        assertEquals(listOf("b"), (layout.items[1] as HomeItem.Folder).games)
        assertNull(layout.items.firstOrNull { it == HomeItem.Game("b") })
    }

    @Test
    fun reorderInFolder() {
        val layout = games("a", "b", "c").merge("b", "a", "F", "f").addToFolder("c", "f").reorderInFolder("f", "c", 0)
        assertEquals(listOf("c", "a", "b"), (layout.items[0] as HomeItem.Folder).games)
        assertTrue(layout.folderOf("c") != null)
    }

    @Test
    fun customCollectionsFollowCollectionsAndSurviveGrouping() {
        val start = HomeLayout().sync(listOf(RomRef("a", "FC")), true, name, newId).withCustomCollections(listOf("x", "y"))
        assertEquals(HomeItem.CustomCollectionItem("x"), start.items[2])
        assertEquals(HomeItem.CustomCollectionItem("y"), start.items[3])
        assertEquals(HomeItem.Collection(CollectionKind.ALL), start.items.last())
        val grouped = start.groupBySystem(listOf(RomRef("a", "FC")), name)
        assertEquals(listOf("x", "y"), grouped.items.filterIsInstance<HomeItem.CustomCollectionItem>().map { it.id })
        val removed = grouped.withCustomCollections(listOf("y"))
        assertEquals(listOf("y"), removed.items.filterIsInstance<HomeItem.CustomCollectionItem>().map { it.id })
    }
}
