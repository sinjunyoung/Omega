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
import com.sinjunyoung.omega.probe.WiiUDisc
import com.sinjunyoung.omega.probe.WiiUMeta
import java.io.ByteArrayOutputStream
import java.io.File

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
                NintendoDisc.probe(rom.file)?.let { header = CartridgeHeader(code = it.serial) }
            } else if (rom.system in SEGA_DISCS) {
                DiscProbe.probe(rom.file)?.let { disc ->
                    header = CartridgeHeader(code = disc.serial)
                    embeddedTitle = disc.title
                }
            } else if (rom.system == GameSystem.PS1 || rom.system == GameSystem.PS2 || rom.system == GameSystem.PSP || rom.system == GameSystem.XBOX) {
                DiscProbe.probe(rom.file)?.let { disc ->
                    header = CartridgeHeader(code = disc.serial)
                    embeddedTitle = disc.title
                    disc.icon?.let {
                        icons.save(rom.key, it)
                        hasIcon = true
                    }
                }
            } else if (rom.system == GameSystem.WIIU) {
                val extension = rom.file.extension.lowercase()
                if (extension == "wud" || extension == "wux") {
                    header = CartridgeHeader(code = WiiUDisc.productCode(rom.file))
                } else if (extension == "rpx") {
                    WiiUMeta.read(rom.file)?.let { meta ->
                        header = CartridgeHeader(code = meta.productCode)
                        embeddedTitle = meta.title
                        meta.iconFile?.let(::wiiUIcon)?.let {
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

    private fun wiiUIcon(file: File): ByteArray? {
        if (file.length() > ICON_LIMIT) {
            return null
        }
        val (width, height, pixels) = WiiUMeta.decodeTga(RomFiles.readBytes(file)) ?: return null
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
