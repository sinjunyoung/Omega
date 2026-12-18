package com.sinjunyoung.omega.ui.home

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.home.CollectionKind
import com.sinjunyoung.omega.home.HomeItem
import com.sinjunyoung.omega.library.RomEntry
import com.sinjunyoung.omega.scraper.ScraperState
import com.sinjunyoung.omega.thumbnail.ThumbnailManager
import com.sinjunyoung.omega.ui.theme.WallpaperTextStyle
import com.sinjunyoung.omega.ui.theme.wallpaperInk
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TileImages(val thumbnail: (RomEntry) -> File?, val icon: (RomEntry) -> File?, val boxart: (RomEntry) -> File?)

private object ImageCache {
    val bitmaps = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
}

private data class LoadedImage(val bitmap: ImageBitmap, val pixelArt: Boolean)

private const val PIXEL_ART_MAX = 32

private const val MAX_DECODE_SIZE = 512

@Composable
private fun rememberRomImage(entry: RomEntry?, images: TileImages): LoadedImage? {
    val revision by ThumbnailManager.revision.collectAsState()
    val scraped by ScraperState.revision.collectAsState()
    val result by produceState<LoadedImage?>(null, entry?.key, entry?.info?.thumb, revision, scraped) {
        if (entry == null) {
            value = null
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val thumbnail = { images.thumbnail(entry)?.takeIf { it.isFile }?.let { load(it)?.let { bitmap -> LoadedImage(bitmap, false) } } }
            val icon = { images.icon(entry)?.takeIf { it.isFile }?.let { load(it)?.let { bitmap -> LoadedImage(bitmap, true) } } }
            val boxart = images.boxart(entry)?.takeIf { it.isFile }?.let { load(it)?.let { bitmap -> LoadedImage(bitmap, false) } }
            boxart ?: if (entry.prefersIcon) icon() ?: thumbnail() else thumbnail() ?: icon()
        }
    }
    return result
}

private fun load(file: File): ImageBitmap? {
    val key = "${file.path}:${file.lastModified()}"
    ImageCache.bitmaps.get(key)?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_DECODE_SIZE) {
        sample *= 2
    }
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap() ?: return null
    ImageCache.bitmaps.put(key, bitmap)
    return bitmap
}

@Composable
fun TileView(
    tile: HomeTile,
    highlighted: Boolean,
    cell: Dp,
    images: TileImages,
    modifier: Modifier = Modifier,
    showSystem: Boolean = false,
    onMenu: (() -> Unit)? = null,
) {
    val iconSize = cell * 0.78f
    val shape = RoundedCornerShape(iconSize * 0.16f)
    Column(
        modifier = modifier.padding(vertical = cell * 0.05f, horizontal = cell * 0.04f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val border = if (highlighted) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
        when (tile) {
            is HomeTile.Game -> GameIcon(tile.entry, border, iconSize, shape, images, showSystem, onMenu)
            is HomeTile.Folder -> FolderIcon(tile.previews, tile.folder.glyph, border, iconSize, shape, images)
        }
        Spacer(modifier = Modifier.height(cell * 0.05f))
        Text(
            text = when (tile) {
                is HomeTile.Game -> tile.entry?.displayTitle ?: File(tile.rom).nameWithoutExtension
                is HomeTile.Folder -> tile.folder.name
            },
            fontSize = (cell.value * 0.105f).coerceIn(10f, 18f).sp,
            lineHeight = (cell.value * 0.13f).coerceIn(12f, 22f).sp,
            style = MaterialTheme.typography.labelMedium.merge(WallpaperTextStyle),
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SystemBadge(entry: RomEntry?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.background(entry?.system?.tileColor() ?: Color.Gray),
    ) {
        Text(
            text = entry?.system?.let { stringResource(it.shortNameRes) } ?: "?",
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.22f).coerceAtLeast(6f).sp,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun RomImage(entry: RomEntry?, images: TileImages, size: Dp, modifier: Modifier = Modifier) {
    val image = rememberRomImage(entry, images)
    if (image == null) {
        SystemBadge(entry, size, modifier)
    } else {
        Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Image(
                bitmap = image.bitmap,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                filterQuality = if (image.pixelArt && image.bitmap.width <= PIXEL_ART_MAX) FilterQuality.None else FilterQuality.Medium,
                modifier = Modifier.fillMaxSize().padding(if (image.pixelArt && image.bitmap.width != image.bitmap.height) size * 0.12f else 0.dp),
            )
        }
    }
}

@Composable
private fun GameIcon(
    entry: RomEntry?,
    border: Modifier,
    size: Dp,
    shape: RoundedCornerShape,
    images: TileImages,
    showSystem: Boolean,
    onMenu: (() -> Unit)?,
) {
    Box(modifier = Modifier.size(size)) {
        RomImage(entry, images, size, Modifier.fillMaxSize().then(border).clip(shape))
        val system = entry?.system
        if (showSystem && system != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(size * 0.04f)
                    .clip(RoundedCornerShape(size * 0.06f))
                    .background(system.tileColor().copy(alpha = 0.55f))
                    .padding(horizontal = size * 0.035f, vertical = size * 0.005f),
            ) {
                Text(
                    stringResource(system.badgeRes),
                    color = Color.White,
                    style = TextStyle(shadow = Shadow(color = Color.Black.copy(alpha = 0.6f), blurRadius = 3f)),
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.11f).coerceAtLeast(7f).sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (onMenu != null) {
            val button = size * 0.3f
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(button)
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onMenu),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(button * 0.72f)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                ) {
                    Icon(Icons.Filled.MoreVert, contentDescription = null, tint = Color.White, modifier = Modifier.size(button * 0.5f))
                }
            }
        }
        if (entry != null && !entry.identified) {
            val badge = size * 0.28f
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(badge)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            ) {
                Text("?", color = MaterialTheme.colorScheme.onError, fontWeight = FontWeight.Bold, fontSize = (badge.value * 0.6f).sp)
            }
        }
    }
}

@Composable
private fun FolderIcon(previews: List<RomEntry>, glyph: String?, border: Modifier, size: Dp, shape: RoundedCornerShape, images: TileImages) {
    val gap = size * 0.05f
    val cellSize = (size - size * 0.2f - gap) / 2
    if (glyph != null && previews.isEmpty()) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(size).then(border).clip(shape).background(wallpaperInk.folder),
        ) {
            Text(glyph, fontSize = (size.value * 0.38f).sp, style = WallpaperTextStyle)
        }
        return
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .then(border)
            .clip(shape)
            .background(wallpaperInk.folder)
            .padding(size * 0.1f),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            for (row in 0 until 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (column in 0 until 2) {
                        val entry = previews.getOrNull(row * 2 + column)
                        val modifier = Modifier.size(cellSize).clip(RoundedCornerShape(cellSize * 0.2f))
                        if (entry != null) {
                            RomImage(entry, images, cellSize, modifier)
                        } else {
                            Box(modifier = modifier)
                        }
                    }
                }
            }
        }
        if (glyph != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(size * 0.3f)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Text(glyph, color = Color.White, fontSize = (size.value * 0.15f).sp)
            }
        }
    }
}

private val HomeItem.Folder.glyph: String?
    get() = collection?.glyph ?: customCollectionId?.let { "◆" }

private val CollectionKind.glyph: String
    get() = when (this) {
        CollectionKind.FAVORITES -> "★"
        CollectionKind.HISTORY -> "↺"
        CollectionKind.ALL -> "▦"
    }
