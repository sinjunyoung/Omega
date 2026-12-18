package com.sinjunyoung.omega.esde

enum class SystemKind { GAMES, AUTO_COLLECTION, CUSTOM_COLLECTION }

object SystemVariables {
    private const val NOT_APPLICABLE = "\b"

    fun build(name: String, fullName: String, themeFolder: String, kind: SystemKind): Map<String, String> {
        val variables = linkedMapOf(
            "system.name" to name,
            "system.theme" to themeFolder,
            "system.fullName" to fullName,
        )
        for ((suffix, target) in listOf("customCollections" to SystemKind.CUSTOM_COLLECTION, "autoCollections" to SystemKind.AUTO_COLLECTION, "noCollections" to SystemKind.GAMES)) {
            val applies = kind == target
            variables["system.name.$suffix"] = if (applies) name else NOT_APPLICABLE
            variables["system.fullName.$suffix"] = if (applies) fullName else NOT_APPLICABLE
            variables["system.theme.$suffix"] = if (applies) themeFolder else NOT_APPLICABLE
        }
        return variables
    }
}
