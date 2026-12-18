package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RandomReader
import com.sinjunyoung.omega.library.RomFiles
import java.io.File

/**
 * A .wua (Cemu's ZArchive): zstd blocks of 64 KiB, then the offset records, the name table and the file tree,
 * found from the footer at the end, as RomForge's WuaReader and Cemu's zarchivereader read it. Each title is a
 * top-level folder named <title id>_v<version> (the game, its update, its DLC); the game's meta/meta.xml and
 * meta/iconTex.tga are read out of it, so a .wua is identified by its product code like the other forms.
 */
object WiiUArchive {
    private const val BLOCK_SIZE = 64 * 1024
    private const val BLOCKS_PER_RECORD = 16
    private const val RECORD_SIZE = 8 + BLOCKS_PER_RECORD * 2
    private const val NODE_SIZE = 16
    private const val FOOTER_SIZE = 16 * 6 + 32 + 8 + 4 + 4
    private const val FOOTER_MAGIC = 0x169f52d6
    private const val FOOTER_VERSION = 0x61bf3a01
    private const val TABLE_LIMIT = 64L shl 20
    private const val FILE_LIMIT = 4L shl 20

    private val TITLE_FOLDER = Regex("^([0-9a-fA-F]{16})_v(\\d+)$")

    /** The game's meta.xml text and icon bytes, or null when this is not a readable .wua. */
    fun readMeta(file: File): WiiUMeta.Raw? = runCatching {
        RomFiles.random(file).use { handle -> Archive.open(handle)?.meta() }
    }.getOrNull()

    private class Node(val isFile: Boolean, val name: String, val start: Long, val size: Long)

    private class Archive(
        private val handle: RandomReader,
        private val dataOffset: Long,
        private val dataSize: Long,
        private val records: ByteArray,
        private val nodes: List<Node>,
    ) {
        private var cachedBlock = -1L
        private var cached: ByteArray? = null

        fun meta(): WiiUMeta.Raw? {
            val root = nodes[0]
            val folders = children(root).filter { !it.isFile }
            // The game's own folder: title type 00050000 (or a demo, 00050002), never the update (0005000E) or DLC (0005000C).
            val game = folders.firstOrNull { folder -> TITLE_FOLDER.find(folder.name)?.groupValues?.get(1)?.let(WiiUMeta::isGameTitleId) == true }
                ?: folders.firstOrNull { folder -> child(folder, "meta") != null && child(folder, "code") != null }
                ?: root.takeIf { child(it, "meta") != null }
                ?: return null
            val meta = child(game, "meta")?.takeIf { !it.isFile } ?: return null
            val xml = child(meta, "meta.xml")?.takeIf { it.isFile }?.let(::read) ?: return null
            val icon = child(meta, "iconTex.tga")?.takeIf { it.isFile }?.let(::read)
            return WiiUMeta.Raw(String(xml, Charsets.UTF_8), icon)
        }

        private fun children(directory: Node): List<Node> =
            (directory.start until directory.start + directory.size).mapNotNull { nodes.getOrNull(it.toInt()) }

        private fun child(directory: Node, name: String): Node? = children(directory).firstOrNull { it.name.equals(name, ignoreCase = true) }

        private fun read(node: Node): ByteArray? {
            if (node.size > FILE_LIMIT) {
                return null
            }
            val output = ByteArray(node.size.toInt())
            var position = node.start
            var written = 0
            while (written < output.size) {
                val blockIndex = position / BLOCK_SIZE
                val inBlock = (position % BLOCK_SIZE).toInt()
                val block = block(blockIndex) ?: return null
                val step = minOf(output.size - written, BLOCK_SIZE - inBlock)
                System.arraycopy(block, inBlock, output, written, step)
                written += step
                position += step
            }
            return output
        }

        private fun block(index: Long): ByteArray? {
            if (index == cachedBlock) {
                return cached
            }
            val record = (index / BLOCKS_PER_RECORD).toInt()
            val sub = (index % BLOCKS_PER_RECORD).toInt()
            val base = record * RECORD_SIZE
            if (base + RECORD_SIZE > records.size) {
                return null
            }
            var offset = records.u64be(base)
            for (i in 0 until sub) {
                offset += records.u16be(base + 8 + i * 2) + 1
            }
            val compressed = records.u16be(base + 8 + sub * 2) + 1
            if (offset + compressed > dataSize) {
                return null
            }
            val raw = ByteArray(compressed)
            handle.seek(dataOffset + offset)
            handle.readFully(raw)
            val data = if (compressed == BLOCK_SIZE) raw else ZstdNative.decompress(raw, BLOCK_SIZE)?.takeIf { it.size == BLOCK_SIZE } ?: return null
            cachedBlock = index
            cached = data
            return data
        }

        companion object {
            fun open(handle: RandomReader): Archive? {
                val length = handle.length()
                if (length <= FOOTER_SIZE) {
                    return null
                }
                val footer = ByteArray(FOOTER_SIZE)
                handle.seek(length - FOOTER_SIZE)
                handle.readFully(footer)
                if (footer.u32be(140) != FOOTER_MAGIC || footer.u32be(136) != FOOTER_VERSION || footer.u64be(128) != length) {
                    return null
                }
                val sections = (0 until 6).map { footer.u64be(it * 16) to footer.u64be(it * 16 + 8) }
                if (sections.any { (offset, size) -> offset < 0 || size < 0 || offset + size > length }) {
                    return null
                }
                val (recordOffset, recordSize) = sections[1]
                val (nameOffset, nameSize) = sections[2]
                val (treeOffset, treeSize) = sections[3]
                if (recordSize % RECORD_SIZE != 0L || treeSize % NODE_SIZE != 0L || treeSize == 0L ||
                    recordSize > TABLE_LIMIT || nameSize > TABLE_LIMIT || treeSize > TABLE_LIMIT) {
                    return null
                }
                val records = handle.bytes(recordOffset, recordSize.toInt())
                val names = handle.bytes(nameOffset, nameSize.toInt())
                val tree = handle.bytes(treeOffset, treeSize.toInt())
                val nodes = (0 until tree.size / NODE_SIZE).map { i ->
                    val at = i * NODE_SIZE
                    val field = tree.u32be(at)
                    val isFile = field and 0x80000000.toInt() != 0
                    val name = name(names, field and 0x7FFFFFFF)
                    if (isFile) {
                        val high = tree.u32be(at + 12).toLong() and 0xFFFFFFFFL
                        val offset = (tree.u32be(at + 4).toLong() and 0xFFFFFFFFL) or ((high and 0xFFFF) shl 32)
                        val size = (tree.u32be(at + 8).toLong() and 0xFFFFFFFFL) or (((high shr 16) and 0xFFFF) shl 32)
                        Node(true, name, offset, size)
                    } else {
                        Node(false, name, tree.u32be(at + 4).toLong() and 0xFFFFFFFFL, tree.u32be(at + 8).toLong() and 0xFFFFFFFFL)
                    }
                }
                if (nodes[0].isFile) {
                    return null
                }
                return Archive(handle, sections[0].first, sections[0].second, records, nodes)
            }

            private fun name(table: ByteArray, offset: Int): String {
                if (offset == 0x7FFFFFFF || offset >= table.size) {
                    return ""
                }
                var at = offset
                var length = table[at].toInt() and 0x7F
                if (table[at].toInt() and 0x80 != 0) {
                    if (at + 1 >= table.size) return ""
                    length = length or ((table[at + 1].toInt() and 0xFF) shl 7)
                    at += 2
                } else {
                    at += 1
                }
                if (at + length > table.size) {
                    return ""
                }
                return String(table, at, length, Charsets.UTF_8)
            }

            private fun RandomReader.bytes(offset: Long, size: Int): ByteArray = ByteArray(size).also {
                seek(offset)
                readFully(it)
            }
        }
    }

    private fun ByteArray.u16be(at: Int): Int = ((this[at].toInt() and 0xFF) shl 8) or (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.u32be(at: Int): Int =
        ((this[at].toInt() and 0xFF) shl 24) or ((this[at + 1].toInt() and 0xFF) shl 16) or
            ((this[at + 2].toInt() and 0xFF) shl 8) or (this[at + 3].toInt() and 0xFF)

    private fun ByteArray.u64be(at: Int): Long = ((u32be(at).toLong() and 0xFFFFFFFFL) shl 32) or (u32be(at + 4).toLong() and 0xFFFFFFFFL)
}
