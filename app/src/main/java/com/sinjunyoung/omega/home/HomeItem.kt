package com.sinjunyoung.omega.home

sealed interface HomeItem {
    val key: String

    data class Game(val rom: String) : HomeItem {
        override val key: String get() = keyOf(rom)

        companion object {
            fun keyOf(rom: String): String = "g:$rom"
        }
    }

    data class Folder(
        val id: String,
        val name: String,
        val games: List<String>,
        val system: String? = null,
    ) : HomeItem {
        override val key: String get() = keyOf(id)

        companion object {
            fun keyOf(id: String): String = "f:$id"
        }
    }
}
