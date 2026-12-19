package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RomFiles
import java.io.File

/**
 * PlayStation 3 games as ARMSX3 (RPCS3) opens them, besides .iso images: a disc dump folder by its PS3_DISC.SFB, and
 * an installed game (a PSN title or a game copied to the console's hard disk) by its PARAM.SFO, the two files
 * rpcs3-libretro's core info names. A game's title ID, title and icon are in PARAM.SFO and ICON0.PNG: under
 * PS3_GAME/ on a disc, beside PARAM.SFO in an installed game.
 */
object Ps3 {
    const val DISC_SFB = "PS3_DISC.SFB"
    const val PARAM_SFO = "PARAM.SFO"
    private const val GAME_FOLDER = "PS3_GAME"
    private const val ICON = "ICON0.PNG"
    private const val EXECUTABLE_FOLDER = "USRDIR"
    private const val EXECUTABLE = "EBOOT.BIN"
    private const val SFO_LIMIT = 64 * 1024
    private const val ICON_LIMIT = 4 * 1024 * 1024

    // RPCS3 checks a PS3_DISC.SFB by these four bytes and nothing else (Emulator::IsValidSfb)
    private const val SFB_MAGIC = ".SFB"

    // PARAM.SFO's CATEGORY: a game installed to the hard disk (HG) and a disc's game (DG). Updates (GD) and the rest
    // have a USRDIR/EBOOT.BIN too but are not games of their own.
    private val GAME_CATEGORIES = setOf("HG", "DG")

    // PARAM.SFO's TITLE_xx is the title in the PS3's system language xx; 09 is Korean (CELL_SYSUTIL_LANG_KOREAN)
    private const val KOREAN_TITLE = "TITLE_09"

    data class Info(val titleId: String?, val title: String?, val icon: ByteArray?)

    fun isDiscSfb(file: File): Boolean = file.name.equals(DISC_SFB, ignoreCase = true)

    fun isParamSfo(file: File): Boolean = file.name.equals(PARAM_SFO, ignoreCase = true)

    /** Path shape only, for what is asked often: the file a PS3 folder game is listed by. */
    fun isGameFile(file: File): Boolean = isDiscSfb(file) || isParamSfo(file)

    /** A disc dump folder (PS3_DISC.SFB beside PS3_GAME/) or an installed game (PARAM.SFO beside USRDIR/EBOOT.BIN): the file to list it by. */
    fun folderGame(children: Array<File>): File? {
        val sfb = children.firstOrNull { it.isFile && isDiscSfb(it) }
        if (sfb != null && children.any { it.isDirectory && it.name.equals(GAME_FOLDER, ignoreCase = true) } && hasSfbMagic(sfb)) {
            return sfb
        }
        val sfo = children.firstOrNull { it.isFile && isParamSfo(it) } ?: return null
        val folder = sfo.parentFile ?: return null
        // A disc dump's PS3_GAME/ is the disc's: found by its PS3_DISC.SFB above when the scan comes from the dump's folder
        if (folder.name.equals(GAME_FOLDER, ignoreCase = true) && folder.parentFile?.listFiles()?.any { it.isFile && isDiscSfb(it) } == true) {
            return null
        }
        val executable = children.firstOrNull { it.isDirectory && it.name.equals(EXECUTABLE_FOLDER, ignoreCase = true) }
            ?.listFiles()?.any { it.isFile && it.name.equals(EXECUTABLE, ignoreCase = true) } == true
        if (!executable) {
            return null
        }
        val category = readSfo(sfo)["CATEGORY"]
        return sfo.takeIf { category in GAME_CATEGORIES }
    }

    /** The title ID, title and icon of a game listed by its PS3_DISC.SFB or PARAM.SFO. */
    fun read(file: File): Info? {
        val (sfo, icon) = when {
            isDiscSfb(file) -> {
                val game = file.parentFile?.listFiles()?.firstOrNull { it.isDirectory && it.name.equals(GAME_FOLDER, ignoreCase = true) } ?: return null
                child(game, PARAM_SFO) to child(game, ICON)
            }
            isParamSfo(file) -> file to file.parentFile?.let { child(it, ICON) }
            else -> return null
        }
        val params = sfo?.let(::readSfo).orEmpty()
        if (params.isEmpty()) {
            return null
        }
        val iconBytes = icon?.takeIf { it.length() in 1..ICON_LIMIT.toLong() }?.let { runCatching { RomFiles.readBytes(it) }.getOrNull() }?.takeIf(::isPng)
        return Info(titleId(params), title(params), iconBytes)
    }

    /** A disc image: PS3_DISC.SFB in its root, and PS3_GAME/PARAM.SFO and ICON0.PNG when they can be read. */
    fun fromIso(iso: Iso9660): DiscInfo? {
        val sfb = iso.readFile(DISC_SFB) ?: return null
        if (sfb.size < SFB_MAGIC.length || String(sfb, 0, SFB_MAGIC.length, Charsets.ISO_8859_1) != SFB_MAGIC) {
            return null
        }
        // A Redump image is encrypted; where these two are not readable without its key, the disc is still a PS3's
        val params = iso.readFile("$GAME_FOLDER/$PARAM_SFO")?.let(ParamSfo::parse).orEmpty()
        val icon = iso.readFile("$GAME_FOLDER/$ICON")?.takeIf(::isPng)
        return DiscInfo(GameSystem.PS3, titleId(params), title(params), icon)
    }

    private fun readSfo(file: File): Map<String, String> =
        file.takeIf { it.length() in 1..SFO_LIMIT.toLong() }
            ?.let { runCatching { ParamSfo.parse(RomFiles.readBytes(it)) }.getOrNull() }
            .orEmpty()

    private fun titleId(params: Map<String, String>): String? =
        params["TITLE_ID"]?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.isNotEmpty() }

    private fun title(params: Map<String, String>): String? =
        (params[KOREAN_TITLE]?.takeIf { it.isNotBlank() } ?: params["TITLE"])?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }

    private fun hasSfbMagic(file: File): Boolean =
        runCatching {
            RomFiles.random(file).use { handle ->
                val head = ByteArray(SFB_MAGIC.length)
                handle.readFully(head)
                String(head, Charsets.ISO_8859_1) == SFB_MAGIC
            }
        }.getOrDefault(false)

    private fun child(folder: File, name: String): File? = folder.listFiles()?.firstOrNull { it.isFile && it.name.equals(name, ignoreCase = true) }

    private fun isPng(bytes: ByteArray): Boolean =
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
}
