package com.sinjunyoung.omega.probe

import com.sinjunyoung.omega.library.RomFiles
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.ScanLog
import java.io.File

data class DiscInfo(
    val system: GameSystem,
    val serial: String?,
    val title: String? = null,
    val icon: ByteArray? = null,
)

object DiscProbe {
    private val ps2BootLine = Regex("^\\s*BOOT2\\s*=", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    private val bootLine = Regex("BOOT2?\\s*=\\s*cdrom0?:\\\\*([^;\\s]+)", RegexOption.IGNORE_CASE)

    private val memo = ProbeMemo()

    fun probe(file: File): DiscInfo? = memo.get(file) { probeFile(file) }

    private fun probeFile(file: File): DiscInfo? = try {
        when (file.extension.lowercase()) {
            "cue" -> DiscImage.openCue(file)?.use { fromImage(it) }
            "iso" -> DiscImage.openIso(file).use { fromImage(it) }
            "cso" -> CsoImage(file).use { fromImage(it) }
            "pbp" -> pbp(file)
            "m3u" -> firstDisc(file)?.let { probe(it) }
            "chd" -> ChdImage(file).use { fromImage(it) }
            "ccd" -> dataTrack(file)?.let { image -> (DiscImage.openCcd(file, image) ?: DiscImage.openIso(image)).use { fromImage(it) } }
            "mds", "toc" -> dataTrack(file)?.let { track -> DiscImage.openIso(track).use { fromImage(it) } }
            "gdi" -> gdi(file)?.use { fromImage(it) }
            else -> null
        }
    } catch (e: Throwable) {
        ScanLog.failed("disc probe", file, e)
        null
    }

    fun firstDisc(m3u: File): File? = discsOf(m3u).firstOrNull()

    fun discsOf(m3u: File): List<File> = try {
        RomFiles.readLines(m3u)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { RomFiles.child(m3u.parentFile, it) }
    } catch (e: Exception) {
        ScanLog.failed("m3u read", m3u, e)
        emptyList()
    }

    /**
     * The image a CloneCD (.ccd → .img), Alcohol (.mds → .mdf) or cdrdao (.toc → its FILE/DATAFILE) description points to.
     * Its first track is read like an .iso, which tells raw 2352-byte sectors from 2048-byte ones by the sync pattern.
     */
    fun dataTrack(file: File): File? = when (file.extension.lowercase()) {
        "ccd" -> sibling(file, "img")
        "mds" -> sibling(file, "mdf")
        "toc" -> tocTracks(file).firstOrNull()?.let { RomFiles.child(file.parentFile, it) }?.takeIf { it.isFile }
        else -> null
    }

    private fun sibling(file: File, extension: String): File? =
        file.parentFile?.listFiles()?.firstOrNull { it.isFile && it.nameWithoutExtension == file.nameWithoutExtension && it.extension.equals(extension, ignoreCase = true) }

    fun tocTracks(toc: File): List<String> = try {
        RomFiles.readLines(toc).mapNotNull { line ->
            Regex("^\\s*(?:DATA)?FILE\\s+\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)
        }.distinct()
    } catch (e: Exception) {
        ScanLog.failed("toc read", toc, e)
        emptyList()
    }

    fun cueTracks(cue: File): List<String> = try {
        RomFiles.readLines(cue).mapNotNull { line ->
            Regex("^\\s*FILE\\s+\"?(.+?)\"?\\s+\\S+\\s*$", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)
        }
    } catch (e: Exception) {
        ScanLog.failed("cue read", cue, e)
        emptyList()
    }

    private fun fromImage(image: DiscImage): DiscInfo? {
        sega(image)?.let { return it }
        pcEngine(image)?.let { return it }
        val iso = Iso9660(image)
        // A PS3 disc by its PS3_DISC.SFB, before the PlayStation checks below
        Ps3.fromIso(iso)?.let { return it }
        val system = iso.systemId
        return when {
            system == null -> XboxDisc.read(image)
            system.contains("PSP", ignoreCase = true) -> psp(iso)
            system.contains("PLAYSTATION", ignoreCase = true) -> playStation(iso)
            else -> XboxDisc.read(image)
        }
    }

    private fun sega(image: DiscImage): DiscInfo? {
        val boot = image.sector(0) ?: return null
        val magic = boot.ascii(0, 16) ?: return null
        return when {
            magic.startsWith("SEGA SEGASATURN") -> DiscInfo(GameSystem.SATURN, serialOf(boot.ascii(0x20, 10)))
            magic.startsWith("SEGA SEGAKATANA") -> DiscInfo(GameSystem.DC, serialOf(boot.ascii(0x40, 10)), boot.ascii(0x80, 0x80)?.trim()?.ifEmpty { null })
            magic.startsWith("SEGADISCSYSTEM") || magic.startsWith("SEGABOOTDISC") -> DiscInfo(GameSystem.SEGACD, segaCdSerial(boot.ascii(0x180, 14)))
            else -> null
        }
    }

    /**
     * A PC Engine CD-ROM² disc: its data track's first sector holds the warning and credits (ares checks
     * "NEC Home Electoronics", misspelt on the discs, at 0x264), the second the IPL boot record whose system name is
     * "PC Engine CD-ROM SYSTEM" at 0x20. The discs carry no catalog number, so games are found by name.
     */
    private fun pcEngine(image: DiscImage): DiscInfo? {
        val credits = image.sector(0)?.ascii(0x264, 21)
        val system = image.sector(1)?.ascii(0x20, 23)
        return if (credits == "NEC Home Electoronics" || system == "PC Engine CD-ROM SYSTEM") DiscInfo(GameSystem.PCECD, null) else null
    }

    private fun serialOf(text: String?): String? =
        text?.trim()?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.length >= 4 }

    private fun segaCdSerial(text: String?): String? {
        val value = text?.trim()?.removePrefix("GM")?.replace(Regex("\\s*-\\s*\\d{2}$"), "") ?: return null
        return serialOf(value)
    }

    private fun gdi(file: File): DiscImage? {
        val line = RomFiles.readLines(file).drop(1).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return null
        val parts = Regex("\"[^\"]*\"|\\S+").findAll(line).map { it.value.trim('"') }.toList()
        if (parts.size < 5) {
            return null
        }
        val sectorSize = parts[3].toIntOrNull() ?: return null
        val track = RomFiles.child(file.parentFile, parts[4]).takeIf { it.isFile } ?: return null
        return RawImage(track, sectorSize, if (sectorSize == 2352) 16 else 0)
    }

    private fun playStation(iso: Iso9660): DiscInfo {
        val config = iso.readFile("SYSTEM.CNF")?.let { String(it, Charsets.ISO_8859_1) } ?: return DiscInfo(GameSystem.PS1, null)
        val system = if (ps2BootLine.containsMatchIn(config)) GameSystem.PS2 else GameSystem.PS1
        val path = bootLine.find(config)?.groupValues?.get(1)
        val serial = path?.substringAfterLast('\\')?.substringAfterLast('/')?.filter { it.isLetterOrDigit() }?.uppercase()?.takeIf { it.length >= 7 }
        return DiscInfo(system, serial)
    }

    private fun psp(iso: Iso9660): DiscInfo {
        val umd = iso.readFile("UMD_DATA.BIN")?.let { String(it, Charsets.ISO_8859_1).substringBefore('|') }
        val sfo = iso.readFile("PSP_GAME/PARAM.SFO")?.let { ParamSfo.parse(it) }.orEmpty()
        val icon = iso.readFile("PSP_GAME/ICON0.PNG")
        val serial = (sfo["DISC_ID"] ?: umd)?.filter { it.isLetterOrDigit() }?.uppercase()
        return DiscInfo(GameSystem.PSP, serial, sfo["TITLE"], icon)
    }

    private fun pbp(file: File): DiscInfo? {
        RomFiles.random(file).use { handle ->
            val header = ByteArray(0x28)
            handle.readFully(header)
            if (header.ascii(0, 4) != "\u0000PBP") {
                return null
            }
            val offsets = (0 until 8).map { header.u32le(0x08 + it * 4) }
            fun section(index: Int): ByteArray? {
                val start = offsets[index]
                val end = offsets.getOrNull(index + 1) ?: handle.length()
                val size = (end - start).coerceIn(0, 2L * 1024 * 1024).toInt()
                if (size == 0) {
                    return null
                }
                val buffer = ByteArray(size)
                handle.seek(start)
                handle.readFully(buffer)
                return buffer
            }
            val sfo = section(0)?.let { ParamSfo.parse(it) }.orEmpty()
            val system = if (sfo["CATEGORY"] == "ME") GameSystem.PS1 else GameSystem.PSP
            return DiscInfo(system, sfo["DISC_ID"], sfo["TITLE"], section(1))
        }
    }
}

object ParamSfo {
    fun parse(data: ByteArray): Map<String, String> {
        if (data.size < 20 || data.ascii(0, 4) != "\u0000PSF") {
            return emptyMap()
        }
        val keyTable = data.u32le(8).toInt()
        val dataTable = data.u32le(12).toInt()
        val count = data.u32le(16).toInt()
        val result = mutableMapOf<String, String>()
        for (i in 0 until count.coerceAtMost(256)) {
            val entry = 20 + i * 16
            if (entry + 16 > data.size) {
                break
            }
            val keyOffset = keyTable + data.u16le(entry)
            val format = data.u16le(entry + 2)
            val length = data.u32le(entry + 4).toInt()
            val valueOffset = dataTable + data.u32le(entry + 12).toInt()
            if (keyOffset >= data.size || valueOffset + length > data.size) {
                continue
            }
            val key = String(data, keyOffset, (keyOffset until data.size).first { data[it].toInt() == 0 } - keyOffset, Charsets.UTF_8)
            if (format == 0x0204 || format == 0x0004) {
                result[key] = String(data, valueOffset, length, Charsets.UTF_8).trimEnd('\u0000')
            }
        }
        return result
    }
}
