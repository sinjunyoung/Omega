package com.sinjunyoung.omega.platform

import java.io.File

/**
 * What the Vita3K core keeps between runs of a game run without installing (its VPK/ZIP, PKG or folder laid out
 * under ux0, the files it starts with decrypted), so that the next start does not lay it all out again; cleared
 * from the platform's system menu. The core's own rules (cores/vita3k/libretro: libretro_installer.cpp's
 * lazy_marker and drop_kept_layout, libretro_lazy_pkg.cpp's keep notes):
 * - ux0/libretro_pkg/lazy_<title id>: ux0/app/<title id> is such a layout, not an install
 * - ux0/libretro_pkg/dlc_<title id>_<DLC>: so is ux0/addcont/<title id>/<DLC>
 * - ux0/libretro_pkg/update_<title id>, rePatch_<title id> and reAddcont/: the layers laid over a game
 * - ux0/libretro_pkg/keep: the notes of all of them
 * - cache/pkg: Persistent Cache
 * A layout goes before its marker: cut short, the marker still says the folder is no install, and the core lays
 * the game out anew. Installs, their markers and the other notes in ux0/libretro_pkg are left alone.
 */
object VitaLayoutCache {
    private const val TITLE_ID = 9

    /** The Vita3K core's folder in the system folder (its pref path). */
    fun root(systemDir: File): File = File(systemDir, "vita3k")

    /** Removes every kept layout; the bytes their files took (a placeholder is an empty file). */
    fun clear(systemDir: File): Long {
        var freed = 0L
        for ((layout, marker) in parts(root(systemDir))) {
            freed += bytes(layout)
            layout.deleteRecursively()
            marker?.delete()
        }
        return freed
    }

    /** Each kept layout, with the marker that goes after it (none for a layer or note folder). */
    private fun parts(root: File): List<Pair<File, File?>> {
        val ux0 = File(root, "ux0")
        val notes = File(ux0, "libretro_pkg")
        val found = ArrayList<Pair<File, File?>>()
        for (entry in notes.listFiles().orEmpty().sortedBy { it.name }) {
            val name = entry.name
            when {
                name.startsWith("lazy_") && entry.isFile -> found += File(ux0, "app/${name.removePrefix("lazy_")}") to entry
                name.startsWith("dlc_") && entry.isFile && name.length > 4 + TITLE_ID + 1 && name[4 + TITLE_ID] == '_' ->
                    found += File(ux0, "addcont/${name.substring(4, 4 + TITLE_ID)}/${name.substring(4 + TITLE_ID + 1)}") to entry
                // (update_choice_<title id> is a note, a file: only the folders are layers)
                entry.isDirectory && (name.startsWith("update_") || name.startsWith("rePatch_") || name == "reAddcont" || name == "keep") ->
                    found += entry to null
            }
        }
        found += File(root, "cache/pkg") to null
        return found
    }

    private fun bytes(file: File): Long = if (file.isDirectory) file.walkBottomUp().filter { it.isFile }.sumOf { it.length() } else file.takeIf { it.isFile }?.length() ?: 0L
}
