package com.sinjunyoung.omega.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.library.RomEntry

private val IconSize = 72.dp
private val IconShape = RoundedCornerShape(18.dp)

@Composable
fun TileView(tile: HomeTile, highlighted: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val border = if (highlighted) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, IconShape) else Modifier
        when (tile) {
            is HomeTile.Game -> GameIcon(tile.entry, border)
            is HomeTile.Folder -> FolderIcon(tile.previews, border)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when (tile) {
                is HomeTile.Game -> tile.entry?.displayTitle ?: tile.rom
                is HomeTile.Folder -> tile.folder.name
            },
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun GameIcon(entry: RomEntry?, border: Modifier) {
    val color = entry?.system?.tileColor() ?: Color.Gray
    Box(modifier = Modifier.size(IconSize)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().then(border).clip(IconShape).background(color),
        ) {
            Text(
                text = entry?.system?.shortName ?: "?",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
        }
        if (entry != null && !entry.identified) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            ) {
                Text("?", color = MaterialTheme.colorScheme.onError, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun FolderIcon(previews: List<RomEntry>, border: Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(IconSize)
            .then(border)
            .clip(IconShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (row in 0 until 2) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (column in 0 until 2) {
                        val entry = previews.getOrNull(row * 2 + column)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(entry?.system?.tileColor() ?: Color.Transparent),
                        ) {
                            if (entry != null) {
                                Text(entry.system.shortName, color = Color.White, fontSize = 7.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
