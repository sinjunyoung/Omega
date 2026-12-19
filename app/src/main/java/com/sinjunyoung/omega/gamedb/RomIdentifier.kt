package com.sinjunyoung.omega.gamedb

import com.sinjunyoung.omega.library.RomFiles
import android.graphics.Bitmap
import android.util.Log
import com.sinjunyoung.omega.core.GameSystem
import com.sinjunyoung.omega.library.FolderGames
import com.sinjunyoung.omega.library.IconStore
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.probe.ByteSource
import com.sinjunyoung.omega.probe.CartridgeHeader
import com.sinjunyoung.omega.probe.CartridgeHeaders
import com.sinjunyoung.omega.probe.CtrImage
import com.sinjunyoung.omega.probe.DiscProbe
import com.sinjunyoung.omega.probe.NdsBanner
import com.sinjunyoung.omega.probe.NintendoDisc
import com.sinjunyoung.omega.probe.VitaContent
import com.sinjunyoung.omega.probe.Ps3
import com.sinjunyoung.omega.probe.WiiUArchive
import com.sinjunyoung.omega.probe.WiiUDisc
import com.sinjunyoung.omega.probe.WiiUMeta
import com.sinjunyoung.omega.probe.WiiUNus
import com.sinjunyoung.omega.probe.Xbox360
import java.io.ByteArrayOutputStream

class RomIdentifier(private val database: GameDatabase, private val icons: IconStore) {
    fun identify(rom: RomEntry): Identification {
        if (!rom.system.identifiable) {
            return Identification(embeddedTitle = FolderGames.embeddedTitle(rom))
        }
        val entryName = rom.archiveEntry?.substringAfterLast('/')
        val region = entryName?.let(NameKey::regionHint) ?: NameKey.regionHint(rom.file.name)
        var header = CartridgeHeader()
        var embeddedTitle: String? = null
        var hasIcon = false
        try {
            if (rom.system.isRomsetArcade) {
                header = CartridgeHeader(code = rom.file.nameWithoutExtension)
            } else if (rom.system == GameSystem.GC || rom.system == GameSystem.WII) {
                val disc = if (rom.file.extension.equals("m3u", ignoreCase = true)) DiscProbe.firstDisc(rom.file) else rom.file
                disc?.let(NintendoDisc::probe)?.let { header = CartridgeHeader(code = it.serial) }
            } else if (rom.system in SEGA_DISCS) {
                DiscProbe.probe(rom.file)?.let { disc ->
                    header = CartridgeHeader(code = disc.serial)
                    embeddedTitle = disc.title
                }
            } else if (rom.system == GameSystem.PCECD) {
                // No catalog number on the disc: found by its file name below.
            } else if (rom.system == GameSystem.PS1 || rom.system == GameSystem.PS2 || rom.system == GameSystem.PSP || rom.system == GameSystem.XBOX) {
                DiscProbe.probe(rom.file)?.let { disc ->
                    header = CartridgeHeader(code = disc.serial)
                    embeddedTitle = disc.title
                    disc.icon?.let {
                        icons.save(rom.key, it)
                        hasIcon = true
                    }
                }
            } else if (rom.system == GameSystem.PS3) {
                // By the title ID in PARAM.SFO: a disc image's from PS3_GAME/ (when it can be read without the disc key),
                // a disc dump's from its PS3_GAME/, an installed game's beside it; the title and ICON0.PNG with it
                val own = if (Ps3.isGameFile(rom.file)) {
                    Ps3.read(rom.file)?.let { Triple(it.titleId, it.title, it.icon) }
                } else {
                    DiscProbe.probe(rom.file)?.let { Triple(it.serial, it.title, it.icon) }
                }
                own?.let { (code, title, icon) ->
                    header = CartridgeHeader(code = code)
                    embeddedTitle = title
                    icon?.let {
                        icons.save(rom.key, it)
                        hasIcon = true
                    }
                }
            } else if (rom.system == GameSystem.XBOX360) {
                // By the title ID: a disc's (an m3u's first) and an extracted game's from default.xex, with the title and
                // icon of its XDBF resource; a package's from its header with its title and thumbnail (.zar and .xcp
                // archives are found by name)
                val extension = rom.file.extension.lowercase()
                when {
                    extension == "iso" || extension == "m3u" -> DiscProbe.probe(rom.file)?.let { disc ->
                        header = CartridgeHeader(code = disc.serial)
                        embeddedTitle = disc.title
                        disc.icon?.let {
                            icons.save(rom.key, it)
                            hasIcon = true
                        }
                    }
                    Xbox360.isDefaultXex(rom.file) -> {
                        header = CartridgeHeader(code = Xbox360.xexTitleId(rom.file))
                        Xbox360.xexTitle(rom.file)?.let { own ->
                            embeddedTitle = own.name
                            own.icon?.let {
                                icons.save(rom.key, it)
                                hasIcon = true
                            }
                        }
                    }
                    Xbox360.isPackagePath(rom.file) -> Xbox360.readPackage(rom.file)?.let { content ->
                        header = CartridgeHeader(code = content.titleId)
                        embeddedTitle = content.title
                        content.thumbnail?.let {
                            icons.save(rom.key, it)
                            hasIcon = true
                        }
                    }
                }
            } else if (rom.system == GameSystem.WIIU) {
                val extension = rom.file.extension.lowercase()
                if (extension == "wud" || extension == "wux" || extension == "iso") {
                    header = CartridgeHeader(code = WiiUDisc.productCode(rom.file))
                } else if (extension == "rpx") {
                    WiiUMeta.read(rom.file)?.let { meta ->
                        header = CartridgeHeader(code = meta.productCode)
                        embeddedTitle = meta.title
                        meta.iconFile?.takeIf { it.length() <= ICON_LIMIT }?.let(RomFiles::readBytes)?.let(::wiiUIcon)?.let {
                            icons.save(rom.key, it)
                            hasIcon = true
                        }
                    }
                } else {
                    // A .wua or a NUS title (title.tmd): meta.xml and the icon read out of the archive or the contents.
                    val raw = if (extension == "wua") WiiUArchive.readMeta(rom.file) else if (WiiUNus.isTitleTmd(rom.file)) WiiUNus.readMeta(rom.file) else null
                    raw?.let { meta ->
                        val parsed = WiiUMeta.parse(meta)
                        header = CartridgeHeader(code = parsed.productCode)
                        embeddedTitle = parsed.title
                        meta.icon?.takeIf { it.size <= ICON_LIMIT }?.let(::wiiUIcon)?.let {
                            icons.save(rom.key, it)
                            hasIcon = true
                        }
                    }
                }
            } else if (rom.system == GameSystem.VITA) {
                VitaContent.read(rom.file)?.let { vita ->
                    header = CartridgeHeader(code = vita.titleId)
                    embeddedTitle = vita.title
                    vita.icon?.let {
                        icons.save(rom.key, it)
                        hasIcon = true
                    }
                }
            } else if (rom.system == GameSystem.N3DS) {
                ByteSource.open(rom.file, rom.archiveEntry).use { source ->
                    CtrImage.read(source)?.let { ctr ->
                        header = CartridgeHeader(code = ctr.code)
                        embeddedTitle = ctr.title
                        ctr.icon?.let {
                            icons.save(rom.key, it)
                            hasIcon = true
                        }
                    }
                }
            } else {
                ByteSource.open(rom.file, rom.archiveEntry).use { source ->
                    header = CartridgeHeaders.read(rom.system, source)
                    if (rom.system == GameSystem.NDS) {
                        NdsBanner.read(source)?.let { banner ->
                            embeddedTitle = banner.title
                            banner.icon?.let {
                                icons.save(rom.key, it)
                                hasIcon = true
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot read ${rom.file.name}: ${e.message}")
        }

        val code = header.code
        var match: MatchKind? = null
        var info = code?.let { database.findById(rom.system, it, region) }?.also { match = MatchKind.CODE }
        if (info == null && header.headerTitle != null && (rom.system == GameSystem.GB || rom.system == GameSystem.GBC)) {
            info = database.findByHeader(rom.system, header.headerTitle!!, header.version, region)?.also { match = MatchKind.HEADER }
        }
        if (info == null && embeddedTitle != null) {
            info = database.findByName(rom.system, embeddedTitle!!, region)?.also { match = MatchKind.EMBEDDED }
        }
        val names = listOfNotNull(entryName?.substringBeforeLast('.'), rom.file.nameWithoutExtension).distinct()
        if (info == null) {
            for (name in names) {
                info = database.findByName(rom.system, name, region)
                if (info != null) {
                    match = MatchKind.NAME
                    break
                }
            }
        }
        if (info == null) {
            for (name in names) {
                info = database.findBySimilarName(rom.system, name, region)
                if (info != null) {
                    match = MatchKind.SIMILAR_NAME
                    break
                }
            }
        }
        Log.i(TAG, "${rom.file.name}: code=${code ?: "-"} header=${header.headerTitle ?: "-"} icon=${if (hasIcon) "yes" else "no"} -> ${info?.name ?: "no match"} (${match ?: "-"})")
        return Identification(code, info, match, embeddedTitle, hasIcon)
    }

    private fun wiiUIcon(tga: ByteArray): ByteArray? {
        val (width, height, pixels) = WiiUMeta.decodeTga(tga) ?: return null
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private companion object {
        const val ICON_LIMIT = 1L shl 20
        const val TAG = "OmegaLibrary"
        val SEGA_DISCS = setOf(GameSystem.SEGACD, GameSystem.SATURN, GameSystem.DC)
    }
}
