package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.core.GameSystem

object XboxDisc {
    private const val SECTOR = 2048
    private const val MAGIC = "MICROSOFT*XBOX*MEDIA"
    private const val VOLUME_SECTOR = 32L
    private const val MAX_DIRECTORY_SECTORS = 64L
    private const val MAX_HEADER_SECTORS = 32
    private const val CERTIFICATE_SIZE = 0x5C
    private const val TITLE_CHARS = 40
    private val partitionSectors = longArrayOf(0L, 0x18300000L / SECTOR, 0xFD90000L / SECTOR, 0x2080000L / SECTOR)

    fun read(image: DiscImage): DiscInfo? {
        for (partition in partitionSectors) {
            val volume = image.sector(partition + VOLUME_SECTOR) ?: continue
            if (volume.ascii(0, MAGIC.length) != MAGIC || volume.ascii(0x7EC, MAGIC.length) != MAGIC) {
                continue
            }
            val root = volume.u32le(20)
            val rootSize = volume.u32le(24)
            findRootFile(image, partition, root, rootSize, "default.xbe")?.let { executable ->
                val certificate = readCertificate(image, partition + executable)
                // The title image of the dashboard ($$XTIMAGE), when there is one
                val icon = XbeImage.read { offset, size -> readBytes(image, partition + executable, offset, size) }?.let(XbeImage::png)
                return DiscInfo(GameSystem.XBOX, certificate?.first, certificate?.second, icon)
            }
            // An Xbox 360 disc (XGD2, XGD3) has the same volume, with default.xex
            val executable = findRootFile(image, partition, root, rootSize, Xbox360.DEFAULT_XEX) ?: return null
            val header = readSectors(image, partition + executable, Xbox360.XEX_PROBE_BYTES / SECTOR)
            val title = XexTitle.read { offset, size -> readBytes(image, partition + executable, offset, size) }
            return DiscInfo(GameSystem.XBOX360, header?.let(Xbox360::xexTitleId), title?.name, title?.icon)
        }
        return null
    }

    private fun findRootFile(image: DiscImage, partition: Long, rootSector: Long, rootSize: Long, fileName: String): Long? {
        val sectors = ((rootSize + SECTOR - 1) / SECTOR).coerceIn(1L, MAX_DIRECTORY_SECTORS)
        for (index in 0 until sectors) {
            val sector = image.sector(partition + rootSector + index) ?: return null
            var offset = 0
            while (offset + 14 <= SECTOR) {
                if (sector.u16le(offset) == 0xFFFF) {
                    break
                }
                val nameLength = sector.u8(offset + 13)
                if (offset + 14 + nameLength > SECTOR) {
                    break
                }
                val name = String(sector, offset + 14, nameLength, Charsets.ISO_8859_1)
                if (name.equals(fileName, ignoreCase = true)) {
                    return sector.u32le(offset + 4)
                }
                offset += (14 + nameLength + 3) and 3.inv()
            }
        }
        return null
    }

    private fun readCertificate(image: DiscImage, start: Long): Pair<String, String?>? {
        val header = readSectors(image, start, 2) ?: return null
        if (header.ascii(0, 4) != "XBEH") {
            return null
        }
        val offset = (header.u32le(0x118) - header.u32le(0x104)).takeIf { it in 0L..(MAX_HEADER_SECTORS * SECTOR - CERTIFICATE_SIZE).toLong() }?.toInt() ?: return null
        val needed = (offset + CERTIFICATE_SIZE + SECTOR - 1) / SECTOR
        val data = if (needed <= 2) header else readSectors(image, start, needed) ?: return null
        val titleId = data.u32le(offset + 8)
        val title = String(data, offset + 0x0C, TITLE_CHARS * 2, Charsets.UTF_16LE).substringBefore('\u0000').trim().ifEmpty { null }
        return serialOf(titleId) to title
    }

    private fun readSectors(image: DiscImage, start: Long, count: Int): ByteArray? {
        val result = ByteArray(count * SECTOR)
        for (index in 0 until count) {
            val sector = image.sector(start + index) ?: return null
            sector.copyInto(result, index * SECTOR)
        }
        return result
    }

    /** [size] bytes at [offset] of a file that starts at sector [start], or fewer where the image ends. */
    private fun readBytes(image: DiscImage, start: Long, offset: Long, size: Int): ByteArray? {
        if (offset < 0 || size < 0) {
            return null
        }
        val result = ByteArray(size)
        var done = 0
        while (done < size) {
            val position = offset + done
            val sector = image.sector(start + position / SECTOR) ?: break
            val inSector = (position % SECTOR).toInt()
            val count = minOf(SECTOR - inSector, size - done)
            sector.copyInto(result, done, inSector, inSector + count)
            done += count
        }
        return if (done == size) result else result.copyOf(done)
    }

    private fun serialOf(titleId: Long): String {
        val first = ((titleId shr 24) and 0xFF).toInt().toChar()
        val second = ((titleId shr 16) and 0xFF).toInt().toChar()
        val number = (titleId and 0xFFFF).toInt()
        return if (first.isLetterOrDigit() && second.isLetterOrDigit()) {
            "$first$second-${number.toString().padStart(3, '0')}"
        } else {
            titleId.toString(16).uppercase().padStart(8, '0')
        }
    }
}
