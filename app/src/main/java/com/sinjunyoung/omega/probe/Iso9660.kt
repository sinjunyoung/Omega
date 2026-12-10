package com.sinjunyoung.omega.probe

class Iso9660(private val image: DiscImage) {
    private val volume: ByteArray? = image.sector(16)?.takeIf { it.ascii(1, 5) == "CD001" }

    val systemId: String? get() = volume?.ascii(8, 32)?.trim()

    fun readFile(path: String): ByteArray? {
        val root = volume ?: return null
        var extent = root.u32le(156 + 2)
        var size = root.u32le(156 + 10)
        val parts = path.split('/').filter { it.isNotEmpty() }
        for ((index, part) in parts.withIndex()) {
            val record = find(extent, size, part) ?: return null
            extent = record.first
            size = record.second
            if (index == parts.lastIndex) {
                return readExtent(extent, size.coerceAtMost(MAX_FILE))
            }
        }
        return null
    }

    private fun find(extent: Long, size: Long, name: String): Pair<Long, Long>? {
        val sectors = ((size + 2047) / 2048).coerceAtMost(64)
        for (s in 0 until sectors) {
            val sector = image.sector(extent + s) ?: return null
            var offset = 0
            while (offset < 2048) {
                val length = sector.u8(offset)
                if (length == 0) {
                    break
                }
                val nameLength = sector.u8(offset + 32)
                if (offset + 33 + nameLength <= 2048) {
                    val entryName = String(sector, offset + 33, nameLength, Charsets.ISO_8859_1).substringBefore(';')
                    if (entryName.equals(name, ignoreCase = true)) {
                        return sector.u32le(offset + 2) to sector.u32le(offset + 10)
                    }
                }
                offset += length
            }
        }
        return null
    }

    private fun readExtent(extent: Long, size: Long): ByteArray? {
        val output = java.io.ByteArrayOutputStream(size.toInt())
        var remaining = size
        var lba = extent
        while (remaining > 0) {
            val sector = image.sector(lba++) ?: return null
            val take = minOf(remaining, 2048L).toInt()
            output.write(sector, 0, take)
            remaining -= take
        }
        return output.toByteArray()
    }

    private companion object {
        const val MAX_FILE = 1024L * 1024
    }
}
