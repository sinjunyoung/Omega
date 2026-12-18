package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.library.ZipNames
import android.util.Log
import java.io.File

/**
 * PlayStation Vita games: a VPK or zip with the game's folder (eboot.bin and sce_sys/param.sfo, at its root or in
 * one folder), that folder itself, found by its eboot.bin, or a game's PKG (its license next to it). Title and title
 * ID come from param.sfo.
 */
object VitaContent {
    class Info(val titleId: String?, val title: String?, val icon: ByteArray?)

    private const val EBOOT = "eboot.bin"
    private const val PARAM = "sce_sys/param.sfo"
    private const val ICON = "sce_sys/icon0.png"
    private const val TAG = "OmegaLibrary"
    private val OVERLAY_FOLDERS = listOf("patch", "addcont", "repatch", "readdcont")
    private const val PARAM_LIMIT = 64 * 1024
    private const val ICON_LIMIT = 1024 * 1024
    private const val PFS_LIMIT = 64 * 1024 * 1024
    private const val FILES_DB = "sce_pfs/files.db"
    private const val UNICV_DB = "sce_pfs/unicv.db"
    private const val WORK_BIN = "sce_sys/package/work.bin"
    private val PNG = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)

    /** Folders laid over the game, the top one first: rePatch over the update (patch) over the game itself. */
    private val OVERLAY_ICON_ORDER = listOf("repatch", "patch")
    private const val PKG_MAGIC = 0x7F504B47
    private const val PKG_HEADER = 0xC0L
    private const val PKG_VITA_GAME = 0x15

    fun isArchiveGame(names: Collection<String>): Boolean {
        val lower = names.map { it.replace('\\', '/').lowercase() }
        return lower.any { name -> name.endsWith(PARAM) && "${name.removeSuffix(PARAM)}$EBOOT" in lower }
    }

    fun isEboot(file: File): Boolean = file.name.equals(EBOOT, ignoreCase = true) && paramOf(file)?.isFile == true

    /** An eboot.bin by name only (no file access): a Vita game kept as a folder. */
    fun isEbootPath(file: File): Boolean = file.name.equals(EBOOT, ignoreCase = true)

    /** A Vita game's own PKG: content type 0x15 with category gd (an update is 0x15 too, with gp; DLC is 0x16). */
    fun isGamePkg(file: File): Boolean = pkgSfo(file)?.let { ParamSfo.parse(it)["CATEGORY"]?.startsWith("gd") } == true

    /**
     * The param.sfo a PKG carries unencrypted in its metadata (item 14), when its content type is a Vita game's
     * (0x15). The header is big-endian: info_offset at 8, info_count at 12; each item is type, size, then its data.
     */
    private fun pkgSfo(file: File): ByteArray? = runCatching {
        RomFiles.random(file).use { pkg ->
            if (pkg.length() < PKG_HEADER || pkg.readInt() != PKG_MAGIC) {
                return@use null
            }
            pkg.seek(8)
            var offset = pkg.readInt().toLong() and 0xFFFFFFFFL
            val count = pkg.readInt()
            var contentType = 0
            var sfoOffset = 0L
            var sfoSize = 0
            repeat(count.coerceIn(0, 64)) {
                if (offset + 16 > pkg.length()) {
                    return@repeat
                }
                pkg.seek(offset)
                val type = pkg.readInt()
                val size = pkg.readInt()
                val first = pkg.readInt()
                val second = pkg.readInt()
                when (type) {
                    2 -> contentType = first
                    14 -> {
                        sfoOffset = first.toLong() and 0xFFFFFFFFL
                        sfoSize = second
                    }
                }
                offset += 8L + (size.toLong() and 0xFFFFFFFFL)
            }
            if (contentType != PKG_VITA_GAME || sfoSize <= 0 || sfoSize > PARAM_LIMIT || sfoOffset + sfoSize > pkg.length()) {
                return@use null
            }
            ByteArray(sfoSize).also {
                pkg.seek(sfoOffset)
                pkg.readFully(it)
            }
        }
    }.getOrNull()

    /** The game's own file in a zip, not one of the update, DLC, rePatch or reAddcont folders bundled beside it. */
    private fun isGameEntry(name: String, suffix: String): Boolean {
        val path = "/" + name.replace('\\', '/').lowercase()
        return path.endsWith(suffix) && OVERLAY_FOLDERS.none { path.contains("/$it/") }
    }

    fun read(file: File): Info? {
        if (file.extension.equals("pkg", ignoreCase = true)) {
            val sfo = pkgSfo(file)?.let(ParamSfo::parse)?.takeIf { it.isNotEmpty() } ?: return null
            return Info(sfo["TITLE_ID"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }, sfo["TITLE"]?.trim()?.takeIf { it.isNotEmpty() }, null)
        }
        val folder = file.name.equals(EBOOT, ignoreCase = true)
        val data = if (folder) {
            sceSys(file, "param.sfo")?.takeIf { it.length() <= PARAM_LIMIT }?.let(RomFiles::readBytes)
        } else {
            ZipNames.readEntry(file, PARAM_LIMIT) { isGameEntry(it, PARAM) }
                ?: ZipNames.readEntry(file, PARAM_LIMIT) { it.replace('\\', '/').lowercase().endsWith(PARAM) }
        } ?: return null
        val sfo = ParamSfo.parse(data)
        if (sfo.isEmpty()) {
            return null
        }
        val titleId = sfo["TITLE_ID"]?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val icon = runCatching { if (folder) folderIcon(file, titleId) else archiveIcon(file, titleId) }
            .onFailure { Log.w(TAG, "${file.name}: cannot read icon0.png", it) }
            .getOrNull()
        if (icon == null) {
            Log.w(TAG, "${file.name}: no icon0.png read (missing, over ${ICON_LIMIT / 1024} KiB, or encrypted with no license or PFS to decrypt it)")
        }
        return Info(titleId, sfo["TITLE"]?.trim()?.takeIf { it.isNotEmpty() }, icon)
    }

    /**
     * The icon the console shows: rePatch's over the update's over the game's, as Vita3K lays them over each other.
     * A folder's icon0.png is used only when it is a PNG; the game's (and an update's) is usually encrypted in its
     * PFS and is then decrypted with that folder's sce_pfs and work.bin.
     */
    private fun archiveIcon(file: File, titleId: String?): ByteArray? {
        val lower = ZipNames.read(file).map { it.replace('\\', '/').lowercase() }
        val game = lower.firstOrNull { isGameEntry(it, PARAM) } ?: lower.firstOrNull { it.endsWith(PARAM) } ?: return null
        val folders = OVERLAY_ICON_ORDER.mapNotNull { overlay ->
            val found = lower.filter { "/$it".contains("/$overlay/") && it.endsWith(ICON) }
            (found.firstOrNull { titleId != null && it.contains("/${titleId.lowercase()}/") } ?: found.firstOrNull())?.removeSuffix(ICON)
        } + game.removeSuffix(PARAM)
        fun entry(path: String, limit: Int): ByteArray? = ZipNames.readEntry(file, limit) { it.replace('\\', '/').lowercase() == path }
        return folders.firstNotNullOfOrNull { prefix ->
            pfsIcon(entry(prefix + ICON, ICON_LIMIT)) { entry(prefix + it, PFS_LIMIT) }
        }
    }

    private fun folderIcon(eboot: File, titleId: String?): ByteArray? {
        val game = eboot.parentFile ?: return null
        val root = game.parentFile?.parentFile
        val folders = OVERLAY_ICON_ORDER.mapNotNull { overlay -> root?.let { child(it, overlay) }?.let { child(it, titleId ?: game.name) } } + game
        return folders.firstNotNullOfOrNull { dir ->
            pfsIcon(path(dir, ICON)?.takeIf { it.length() <= ICON_LIMIT }?.let(RomFiles::readBytes)) { name ->
                path(dir, name)?.takeIf { it.length() <= PFS_LIMIT }?.let(RomFiles::readBytes)
            }
        }
    }

    /** icon0.png as it is when it is a PNG, else decrypted out of the PFS whose files `read` gives (VitaPfs). */
    private fun pfsIcon(icon: ByteArray?, read: (String) -> ByteArray?): ByteArray? {
        if (icon == null || isPng(icon)) {
            return icon
        }
        val filesDb = read(FILES_DB) ?: return null
        val unicvDb = read(UNICV_DB) ?: return null
        val workBin = read(WORK_BIN) ?: return null
        return VitaPfs.decrypt(icon, filesDb, unicvDb, workBin)?.takeIf(::isPng)
    }

    private fun isPng(data: ByteArray): Boolean = data.size >= PNG.size && PNG.indices.all { data[it] == PNG[it] }

    private fun child(dir: File, name: String): File? = dir.listFiles()?.firstOrNull { it.name.equals(name, ignoreCase = true) }

    private fun path(dir: File, relative: String): File? = relative.split('/').fold(dir as File?) { at, name -> at?.let { child(it, name) } }?.takeIf { it.isFile }

    private fun paramOf(eboot: File): File? = sceSys(eboot, "param.sfo")

    private fun sceSys(eboot: File, name: String): File? {
        val folder = eboot.parentFile ?: return null
        val sceSys = folder.listFiles()?.firstOrNull { it.isDirectory && it.name.equals("sce_sys", ignoreCase = true) } ?: return null
        return sceSys.listFiles()?.firstOrNull { it.isFile && it.name.equals(name, ignoreCase = true) }
    }
}
