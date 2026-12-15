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

        val collection: CollectionKind? get() = CollectionKind.ofFolderId(id)

        val customCollectionId: String? get() = CustomCollectionItem.idOf(id)

        companion object {
            fun keyOf(id: String): String = "f:$id"
        }
    }

    data class Collection(val kind: CollectionKind) : HomeItem {
        override val key: String get() = Folder.keyOf(kind.folderId)
    }

    data class CustomCollectionItem(val id: String) : HomeItem {
        override val key: String get() = Folder.keyOf(folderId)

        val folderId: String get() = folderIdOf(id)

        companion object {
            private const val PREFIX = "@c:"

            fun folderIdOf(id: String): String = "$PREFIX$id"

            fun idOf(folderId: String): String? = folderId.takeIf { it.startsWith(PREFIX) }?.removePrefix(PREFIX)
        }
    }
}

enum class CollectionKind(val id: String) {
    FAVORITES("favorites"),
    HISTORY("history"),
    ALL("all"),
    ;

    val folderId: String get() = "@$id"

    companion object {
        fun ofFolderId(folderId: String): CollectionKind? = entries.firstOrNull { it.folderId == folderId }

        fun ofId(id: String): CollectionKind? = entries.firstOrNull { it.id == id }
    }
}
