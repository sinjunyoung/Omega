package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.ZipNames
import java.io.File

/**
 * PlayStation Vita games: a VPK or zip with the game's folder (eboot.bin and sce_sys/param.sfo, at its root or in
 * one folder), or that folder itself, found by its eboot.bin. Title and title ID come from param.sfo.
 */
object VitaContent {
    class Info(val titleId: String?, val title: String?, val icon: ByteArray?)

    private const val EBOOT = "eboot.bin"
    private const val PARAM = "sce_sys/param.sfo"
    private const val ICON = "sce_sys/icon0.png"
    private const val PARAM_LIMIT = 64 * 1024
    private const val ICON_LIMIT = 1024 * 1024

    fun isArchiveGame(names: Collection<String>): Boolean {
        val lower = names.map { it.replace('\\', '/').lowercase() }
        return lower.any { name -> name.endsWith(PARAM) && "${name.removeSuffix(PARAM)}$EBOOT" in lower }
    }

    fun isEboot(file: File): Boolean = file.name.equals(EBOOT, ignoreCase = true) && paramOf(file)?.isFile == true

    fun read(file: File): Info? {
        val folder = file.name.equals(EBOOT, ignoreCase = true)
        val data = if (folder) {
            sceSys(file, "param.sfo")?.takeIf { it.length() <= PARAM_LIMIT }?.readBytes()
        } else {
            ZipNames.readEntry(file, PARAM_LIMIT) { it.replace('\\', '/').lowercase().endsWith(PARAM) }
        } ?: return null
        val sfo = ParamSfo.parse(data)
        if (sfo.isEmpty()) {
            return null
        }
        val icon = runCatching {
            if (folder) {
                sceSys(file, "icon0.png")?.takeIf { it.length() <= ICON_LIMIT }?.readBytes()
            } else {
                ZipNames.readEntry(file, ICON_LIMIT) { it.replace('\\', '/').lowercase().endsWith(ICON) }
            }
        }.getOrNull()
        return Info(sfo["TITLE_ID"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }, sfo["TITLE"]?.trim()?.takeIf { it.isNotEmpty() }, icon)
    }

    private fun paramOf(eboot: File): File? = sceSys(eboot, "param.sfo")

    private fun sceSys(eboot: File, name: String): File? {
        val folder = eboot.parentFile ?: return null
        val sceSys = folder.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("sce_sys", ignoreCase = true) } ?: return null
        return sceSys.listFiles()?.firstOrNull { it.isFile && it.name.equals(name, ignoreCase = true) }
    }
}
