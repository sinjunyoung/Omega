package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.RandomReader
import com.sinjunyoung.omega.library.RomFiles
import java.io.File
import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * PlayStation 3 games as Omega lists them: disc images (.iso), found by PS3_DISC.SFB in their root, and game PKGs (a
 * PSN title, installed by the core the first time it starts). The title ID, title and icon are in PARAM.SFO and
 * ICON0.PNG: under PS3_GAME/ on a disc, inside the encrypted file table of a PKG.
 */
object Ps3 {
    private const val DISC_SFB = "PS3_DISC.SFB"
    private const val GAME_FOLDER = "PS3_GAME"
    private const val PARAM_SFO = "PARAM.SFO"
    private const val ICON = "ICON0.PNG"
    private const val SFO_LIMIT = 64 * 1024
    private const val ICON_LIMIT = 4 * 1024 * 1024

    // RPCS3 checks a PS3_DISC.SFB by these four bytes and nothing else (Emulator::IsValidSfb)
    private const val SFB_MAGIC = ".SFB"

    // PARAM.SFO's TITLE_xx is the title in the PS3's system language xx; 09 is Korean (CELL_SYSUTIL_LANG_KOREAN)
    private const val KOREAN_TITLE = "TITLE_09"

    // A game installed to the hard disk: what a PSN game's PKG holds. An update's is GD, DLC has none.
    private const val GAME_CATEGORY = "HG"

    // The PKG layout of RPCS3's Crypto/unpkg.h (PKGHeader, PKGEntry), big-endian
    private const val PKG_MAGIC = 0x7F504B47
    private const val PKG_HEADER = 0xC0
    private const val PKG_RELEASE = 0x8000
    private const val PKG_DEBUG = 0x0000
    private const val PKG_PLATFORM_PS3 = 0x0001
    private const val PKG_ENTRY = 32
    private const val PKG_MAX_ENTRIES = 0x10000
    private const val PKG_NAME_LIMIT = 1024

    // PKG_AES_KEY of RPCS3's Crypto/key_vault.h: the key of a retail PS3 PKG's data
    private val PKG_AES_KEY = byteArrayOf(
        0x2e, 0x7b, 0x71, 0xd7.toByte(), 0xc9.toByte(), 0xc9.toByte(), 0xa1.toByte(), 0x4e,
        0xa3.toByte(), 0x22, 0x1f, 0x18, 0x88.toByte(), 0x28, 0xb8.toByte(), 0xf8.toByte(),
    )
    private val COUNTER_MODULUS: BigInteger = BigInteger.ONE.shiftLeft(128)

    data class Info(val titleId: String?, val title: String?, val icon: ByteArray?)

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

    /** A PS3 game's own PKG: its PARAM.SFO says it is a game (HG), not an update (GD) or DLC (none). */
    fun isGamePkg(file: File): Boolean = pkgFiles(file, withIcon = false)?.first?.get("CATEGORY") == GAME_CATEGORY

    /**
     * The title ID a PS3 PKG is for, from the content ID in its header (UP0001-NPUB30001_00-...), as RPCS3's installer
     * names its folder: a game's, and its updates' and DLC's, which have no PARAM.SFO to say so.
     */
    fun pkgTitleId(file: File): String? = runCatching {
        RomFiles.random(file).use { reader ->
            Pkg.open(reader) ?: return@use null
            val header = ByteArray(PKG_HEADER)
            reader.seek(0)
            reader.readFully(header)
            val contentId = String(header, 0x30, 48, Charsets.US_ASCII).substringBefore('\u0000')
            contentId.takeIf { it.length >= 16 && it[6] == '-' }?.substring(7, 16)?.uppercase()
        }
    }.getOrNull()

    /** The title ID, title and icon of a PS3 game's PKG. */
    fun readPkg(file: File): Info? {
        val (params, icon) = pkgFiles(file, withIcon = true) ?: return null
        return Info(titleId(params), title(params), icon)
    }

    /** PARAM.SFO (parsed) and ICON0.PNG of a PS3 PKG, read out of its encrypted data. */
    private fun pkgFiles(file: File, withIcon: Boolean): Pair<Map<String, String>, ByteArray?>? = runCatching {
        RomFiles.random(file).use { reader ->
            val pkg = Pkg.open(reader) ?: return@use null
            val sfo = pkg.file(PARAM_SFO, SFO_LIMIT)?.let(ParamSfo::parse)?.takeIf { it.isNotEmpty() } ?: return@use null
            val icon = if (withIcon) pkg.file(ICON, ICON_LIMIT)?.takeIf(::isPng) else null
            sfo to icon
        }
    }.getOrNull()

    private class Pkg(private val reader: RandomReader, private val header: ByteArray) {
        private val release = u16(header, 4) == PKG_RELEASE
        private val dataOffset = u64(header, 0x20)
        private val dataSize = u64(header, 0x28)
        private val fileCount = u32(header, 0x14).toInt()
        private val counter = BigInteger(1, header.copyOfRange(0x70, 0x80))

        private class Entry(val nameOffset: Long, val nameSize: Int, val fileOffset: Long, val fileSize: Long)

        private val entries: List<Entry> by lazy {
            val table = decrypt(0, fileCount * PKG_ENTRY) ?: return@lazy emptyList()
            (0 until fileCount).map { index ->
                val at = index * PKG_ENTRY
                Entry(u32(table, at), u32(table, at + 4).toInt(), u64(table, at + 8), u64(table, at + 16))
            }
        }

        /** A file in the package's root by its name, when it is at most [limit] bytes. */
        fun file(name: String, limit: Int): ByteArray? {
            val entry = entries.firstOrNull { entry ->
                entry.nameSize in 1..PKG_NAME_LIMIT &&
                    decrypt(entry.nameOffset, entry.nameSize)?.let { String(it, Charsets.UTF_8).trimEnd('\u0000') }.equals(name, ignoreCase = true)
            } ?: return null
            if (entry.fileSize !in 1..limit.toLong()) {
                return null
            }
            return decrypt(entry.fileOffset, entry.fileSize.toInt())
        }

        /** [size] bytes at [offset] of the encrypted data, decrypted as RPCS3's package_reader::decrypt does. */
        private fun decrypt(offset: Long, size: Int): ByteArray? {
            if (offset < 0 || size <= 0 || offset + size > dataSize) {
                return null
            }
            val start = offset - offset % 16
            val length = (((offset + size - start) + 15) / 16 * 16).toInt()
            val data = ByteArray(length)
            val available = minOf(length.toLong(), dataSize - start).toInt()
            reader.seek(dataOffset + start)
            reader.readFully(data, 0, available)
            val block = start / 16
            if (release) {
                val iv = counter.add(BigInteger.valueOf(block)).mod(COUNTER_MODULUS).toByteArray().let { bytes ->
                    ByteArray(16).also { bytes.copyInto(it, maxOf(0, 16 - bytes.size), maxOf(0, bytes.size - 16)) }
                }
                val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(PKG_AES_KEY, "AES"), IvParameterSpec(iv))
                cipher.doFinal(data, 0, length).copyInto(data)
            } else {
                // A debug package: each 16-byte block is XORed with SHA-1 of qa_digest[0] twice, qa_digest[1] twice, then
                // three zero words and the block number (all big-endian 64-bit)
                val input = ByteArray(64)
                header.copyInto(input, 0, 0x60, 0x68)
                header.copyInto(input, 8, 0x60, 0x68)
                header.copyInto(input, 16, 0x68, 0x70)
                header.copyInto(input, 24, 0x68, 0x70)
                val sha1 = MessageDigest.getInstance("SHA-1")
                for (index in 0 until length / 16) {
                    val number = block + index
                    for (byte in 0..7) input[56 + byte] = (number shr (56 - 8 * byte)).toByte()
                    val hash = sha1.digest(input)
                    for (byte in 0..15) data[index * 16 + byte] = (data[index * 16 + byte].toInt() xor hash[byte].toInt()).toByte()
                }
            }
            val from = (offset - start).toInt()
            return data.copyOfRange(from, from + size)
        }

        companion object {
            fun open(reader: RandomReader): Pkg? {
                if (reader.length() < PKG_HEADER) {
                    return null
                }
                val header = ByteArray(PKG_HEADER)
                reader.seek(0)
                reader.readFully(header)
                val type = u16(header, 4)
                if (u32(header, 0).toInt() != PKG_MAGIC || u16(header, 6) != PKG_PLATFORM_PS3 || (type != PKG_RELEASE && type != PKG_DEBUG)) {
                    return null
                }
                val files = u32(header, 0x14)
                val dataOffset = u64(header, 0x20)
                val dataSize = u64(header, 0x28)
                if (files !in 1..PKG_MAX_ENTRIES.toLong() || dataOffset < PKG_HEADER || dataSize <= 0 || dataOffset + dataSize > reader.length()) {
                    return null
                }
                return Pkg(reader, header)
            }
        }
    }

    private fun titleId(params: Map<String, String>): String? =
        params["TITLE_ID"]?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.isNotEmpty() }

    private fun title(params: Map<String, String>): String? =
        (params[KOREAN_TITLE]?.takeIf { it.isNotBlank() } ?: params["TITLE"])?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }

    private fun u16(data: ByteArray, at: Int): Int = ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)

    private fun u32(data: ByteArray, at: Int): Long = (u16(data, at).toLong() shl 16) or u16(data, at + 2).toLong()

    private fun u64(data: ByteArray, at: Int): Long = (u32(data, at) shl 32) or u32(data, at + 4)

    private fun isPng(bytes: ByteArray): Boolean =
        bytes.size > 8 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() && bytes[3] == 'G'.code.toByte()
}
