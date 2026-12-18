package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RandomReader
import com.sinjunyoung.omega.library.RomFiles
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A Wii U title in NUS form (title.tmd, title.tik, one encrypted <content id>.app per content), the folder Cemu
 * loads by its title.tmd. The ticket's title key opens the contents, as RomForge's WupTitleSource reads them:
 * content 0 is the FST, and meta/meta.xml and meta/iconTex.tga are read out of the content the FST puts them in,
 * so the title is identified by its product code like a disc. No keys.txt is needed, the ticket carries the key.
 */
object WiiUNus {
    const val TMD_NAME = "title.tmd"
    private const val TIK_NAME = "title.tik"
    private const val TMD_LIMIT = 1 shl 20
    private const val FST_LIMIT = 64 shl 20
    private const val FILE_LIMIT = 4 shl 20
    private const val HASHED_BLOCK = 0x10000
    private const val HASHED_HEADER = 0x400
    private const val HASHED_DATA = 0xFC00

    private val COMMON_KEY = byteArrayOf(
        0xD7.toByte(), 0xB0.toByte(), 0x04, 0x02, 0x65, 0x9B.toByte(), 0xA2.toByte(), 0xAB.toByte(),
        0xD2.toByte(), 0xCB.toByte(), 0x0D, 0xB2.toByte(), 0x7F, 0xA2.toByte(), 0xB6.toByte(), 0x56,
    )

    /** A title.tmd with its title.tik beside it: the file the scanner takes for a NUS folder. */
    fun isTitleTmd(file: File): Boolean =
        file.name.equals(TMD_NAME, ignoreCase = true) && file.parentFile?.listFiles()?.any { it.isFile && it.name.equals(TIK_NAME, ignoreCase = true) } == true

    /** The title ID in a title.tmd (16 hex digits), read without the contents. */
    fun titleId(tmd: File): String? = runCatching { parseTmd(RomFiles.readBytes(tmd).takeIf { it.size <= TMD_LIMIT } ?: return null)?.titleId }.getOrNull()

    fun readMeta(tmd: File): WiiUMeta.Raw? = runCatching {
        val folder = tmd.parentFile ?: return null
        val children = folder.listFiles().orEmpty().filter { it.isFile }
        val parsed = parseTmd(RomFiles.readBytes(tmd).takeIf { it.size <= TMD_LIMIT } ?: return null) ?: return null
        val tik = children.firstOrNull { it.name.equals(TIK_NAME, ignoreCase = true) } ?: return null
        val key = titleKey(RomFiles.readBytes(tik)) ?: return null
        Title(children, parsed.contents, key).meta()
    }.getOrNull()

    private class Content(val id: Long, val index: Int, val type: Int)

    private class Tmd(val titleId: String, val contents: List<Content>)

    private fun parseTmd(tmd: ByteArray): Tmd? {
        if (tmd.size < 4) return null
        val body = when (tmd.u32be(0)) {
            0x00010000, 0x00010003 -> 0x240
            0x00010001, 0x00010004 -> 0x140
            0x00010002, 0x00010005 -> 0x080
            else -> return null
        }
        if (tmd.size < body + 0xA0) return null
        val titleId = "%016X".format(tmd.u64be(body + 0x4C))
        val count = tmd.u16be(body + 0x9E)
        val table = body + 0xC4 + 64 * 36
        if (tmd.size < table + count * 48) return null
        val contents = (0 until count).map { i ->
            val at = table + i * 48
            Content(tmd.u32be(at).toLong() and 0xFFFFFFFFL, tmd.u16be(at + 4), tmd.u16be(at + 6))
        }
        return Tmd(titleId, contents)
    }

    private fun titleKey(ticket: ByteArray): ByteArray? {
        if (ticket.size < 0x1E4) return null
        val iv = ByteArray(16)
        System.arraycopy(ticket, 0x1DC, iv, 0, 8)
        return decrypt(ticket.copyOfRange(0x1BF, 0x1BF + 16), COMMON_KEY, iv)
    }

    private class Entry(val isDirectory: Boolean, val name: String, val offset: Long, val size: Long, val cluster: Int)

    private class Title(private val files: List<File>, private val contents: List<Content>, private val key: ByteArray) {
        private lateinit var entries: List<Entry>
        private val hashed = HashSet<Int>()
        private var offsetFactor = 1L

        fun meta(): WiiUMeta.Raw? {
            val fstContent = contents.firstOrNull { it.index == 0 } ?: return null
            val fst = open(fstContent)?.use { handle ->
                val size = handle.length()
                if (size > FST_LIMIT || size % 16 != 0L) return null
                val data = ByteArray(size.toInt())
                handle.readFully(data)
                decrypt(data, key, contentIv(0))
            } ?: return null
            if (!parseFst(fst)) return null
            val xml = find("meta/meta.xml")?.let(::read) ?: return null
            val icon = find("meta/iconTex.tga")?.let(::read)
            return WiiUMeta.Raw(String(xml, Charsets.UTF_8), icon)
        }

        private fun parseFst(fst: ByteArray): Boolean {
            if (fst.size < 0x20 || fst.u32be(0) != 0x46535400) return false
            offsetFactor = fst.u32be(4).toLong() and 0xFFFFFFFFL
            val clusters = fst.u32be(8)
            if (clusters !in 0..4096) return false
            for (i in 0 until clusters) {
                if ((fst[0x20 + i * 0x20 + 0x14].toInt() and 0xFF) == 2) hashed += i
            }
            val fileTable = 0x20 + clusters * 0x20
            val count = fst.u32be(fileTable + 8)
            val nameTable = fileTable + count * 0x10
            if (count <= 0 || nameTable > fst.size) return false
            entries = (0 until count).map { i ->
                val at = fileTable + i * 0x10
                val typeAndName = fst.u32be(at)
                val isDirectory = (typeAndName ushr 24) and 1 != 0
                val name = if (i == 0) "" else cString(fst, nameTable + (typeAndName and 0xFFFFFF))
                Entry(isDirectory, name, fst.u32be(at + 4).toLong() and 0xFFFFFFFFL, fst.u32be(at + 8).toLong() and 0xFFFFFFFFL, fst.u16be(at + 0xE))
            }
            return true
        }

        /** A path from the FST's root; a directory's size is the index past its last entry. */
        private fun find(path: String): Entry? {
            var start = 1
            var end = entries[0].size.toInt()
            var found: Entry? = null
            for (part in path.split('/')) {
                var index = start
                var match = -1
                while (index < end && index < entries.size) {
                    val entry = entries[index]
                    if (entry.name.equals(part, ignoreCase = true)) {
                        match = index
                        break
                    }
                    index = if (entry.isDirectory) entry.size.toInt() else index + 1
                }
                if (match < 0) return null
                found = entries[match]
                start = match + 1
                end = if (found.isDirectory) found.size.toInt() else start
            }
            return found?.takeIf { !it.isDirectory }
        }

        private fun read(entry: Entry): ByteArray? {
            if (entry.size > FILE_LIMIT) return null
            val content = contents.firstOrNull { it.index == entry.cluster } ?: return null
            val position = entry.offset * offsetFactor
            return open(content)?.use { handle ->
                if (entry.cluster in hashed) readHashed(handle, content.index, position, entry.size.toInt()) else readRaw(handle, content.index, position, entry.size.toInt())
            }
        }

        /** Plain AES-CBC over the whole content: start at the 16-byte block, the block before it is the IV. */
        private fun readRaw(handle: RandomReader, index: Int, position: Long, size: Int): ByteArray? {
            val start = position and 15L.inv()
            val end = (position + size + 15) and 15L.inv()
            if (end > handle.length()) return null
            val iv = if (start == 0L) contentIv(index) else ByteArray(16).also {
                handle.seek(start - 16)
                handle.readFully(it)
            }
            val data = ByteArray((end - start).toInt())
            handle.seek(start)
            handle.readFully(data)
            val plain = decrypt(data, key, iv) ?: return null
            val skip = (position - start).toInt()
            return plain.copyOfRange(skip, skip + size)
        }

        /** 64 KiB blocks: an encrypted 0x400 hash header, then 0xFC00 bytes whose IV is that block's H0 hash. */
        private fun readHashed(handle: RandomReader, index: Int, position: Long, size: Int): ByteArray? {
            val output = ByteArray(size)
            var at = position
            var written = 0
            while (written < size) {
                val block = at / HASHED_DATA
                val inBlock = (at % HASHED_DATA).toInt()
                val raw = ByteArray(HASHED_BLOCK)
                if ((block + 1) * HASHED_BLOCK > handle.length()) return null
                handle.seek(block * HASHED_BLOCK)
                handle.readFully(raw)
                val header = decrypt(raw.copyOfRange(0, HASHED_HEADER), key, contentIv(index)) ?: return null
                val h0 = (block % 16).toInt()
                val iv = header.copyOfRange(h0 * 20, h0 * 20 + 16)
                if (h0 == 0) {
                    iv[0] = (iv[0].toInt() xor (index shr 8)).toByte()
                    iv[1] = (iv[1].toInt() xor index).toByte()
                }
                val data = decrypt(raw.copyOfRange(HASHED_HEADER, HASHED_BLOCK), key, iv) ?: return null
                val step = minOf(size - written, HASHED_DATA - inBlock)
                System.arraycopy(data, inBlock, output, written, step)
                written += step
                at += step
            }
            return output
        }

        /** <content id>.app, or the bare content id some dumps use, in either case. */
        private fun open(content: Content): RandomReader? {
            val id = "%08x".format(content.id)
            val file = files.firstOrNull { it.name.equals("$id.app", ignoreCase = true) } ?: files.firstOrNull { it.name.equals(id, ignoreCase = true) } ?: return null
            return RomFiles.random(file)
        }
    }

    private fun contentIv(index: Int): ByteArray = ByteArray(16).also {
        it[0] = (index shr 8).toByte()
        it[1] = index.toByte()
    }

    private fun decrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray? = runCatching {
        Cipher.getInstance("AES/CBC/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(data)
        }
    }.getOrNull()

    private fun cString(data: ByteArray, offset: Int): String {
        if (offset !in data.indices) return ""
        var end = offset
        while (end < data.size && data[end] != 0.toByte()) end++
        return String(data, offset, end - offset, Charsets.UTF_8)
    }

    private fun ByteArray.u16be(at: Int): Int = ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.u32be(at: Int): Int =
        ((this[at].toInt() and 0xFF) shl 24) or ((this[at + 1].toInt() and 0xFF) shl 16) or
            ((this[at + 2].toInt() and 0xFF) shl 8) or (this[at + 3].toInt() and 0xFF)

    private fun ByteArray.u64be(at: Int): Long = ((u32be(at).toLong() and 0xFFFFFFFFL) shl 32) or (u32be(at + 4).toLong() and 0xFFFFFFFFL)
}
