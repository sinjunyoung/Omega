package com.sinjunyoung.omega.gamedb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameKeyTest {
    @Test
    fun matchesDatabaseBuilderKeys() {
        assertEquals("legendofzeldaalinktopast", NameKey.of("Legend of Zelda, The - A Link to the Past (USA)"))
        assertEquals("pokemonrubyversion", NameKey.of("Pokémon - Ruby Version (USA, Europe) (Rev 2)"))
        assertEquals("marioandluigisuperstarsaga", NameKey.of("Mario & Luigi - Superstar Saga [T+Kor]"))
        assertEquals("포켓몬스터루비", NameKey.of("포켓몬스터 루비 (한글패치)"))
        assertEquals("supermariobros3", NameKey.of("Super Mario Bros. 3 {Hack}"))
        assertEquals("kirbysdreamland", NameKey.of("Kirby's Dream Land"))
    }

    @Test
    fun buildsSimilarNameVariants() {
        val dragonQuest = NameKey.variants("Dragon Quest 4 (Jap2Kor_v0.9.3_260930)")
        assertEquals(true, "dragonquestiv" in dragonQuest)
        val finalFantasy = NameKey.variants("Final Fantasy VI (Jap2Kor_v1.1)")
        assertEquals(true, "finalfantasy6" in finalFantasy)
        assertEquals(true, "langrisserder" in NameKey.variants("Der Langrisser (Jap2Kor_v1.03)"))
        assertEquals(listOf("dragonquestiii"), NameKey.mainTitles("Dragon Quest III - Soshite Densetsu e... (Jap2Kor)"))
        assertEquals(emptyList<String>(), NameKey.mainTitles("Mystic Ark"))
    }

    @Test
    fun normalizesSerials() {
        assertEquals("MK105400", NameKey.idKey("GM MK-1054 -00"))
        assertEquals("SLPS01234", NameKey.idKey("SLPS_012.34"))
        assertEquals("ULJM05001", NameKey.idKey("ULJM-05001"))
        assertEquals("NSME", NameKey.idKey("NSME"))
    }

    @Test
    fun readsRegionFromFileName() {
        assertEquals("Japan", NameKey.regionHint("Rockman (J) [T+Kor].gba"))
        assertEquals("USA", NameKey.regionHint("Zelda (USA, Europe).sfc"))
        assertNull(NameKey.regionHint("포켓몬스터.gba"))
    }

    @Test
    fun movesLeadingArticle() {
        assertEquals("The Legend of Zelda - A Link to the Past", Titles.pretty("Legend of Zelda, The - A Link to the Past"))
        assertEquals("Super Mario World", Titles.pretty("Super Mario World"))
    }
}
