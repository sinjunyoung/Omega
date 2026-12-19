package com.sinjunyoung.omega.ui.game

import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.core.DiscState
import com.sinjunyoung.omega.core.VideoFilter
import com.sinjunyoung.omega.emulation.FastForwardSpeed
import com.sinjunyoung.omega.game.DsLayout
import com.sinjunyoung.omega.game.ScreenFit
import com.sinjunyoung.omega.game.GraphicsMode
import com.sinjunyoung.omega.game.RendererMode
import com.sinjunyoung.omega.game.StateSlot
import com.sinjunyoung.omega.ui.common.MenuSwitch
import com.sinjunyoung.omega.ui.common.SidePanel
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingValue
import com.sinjunyoung.omega.coresetting.SettingGroup
import com.sinjunyoung.omega.ui.video.coreSettingValueLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Date

// The game menu's save and load pages: the ten state slots, each with its picture and time

@Composable
internal fun SlotPage(saving: Boolean, actions: GameMenuActions, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val slots = remember(revision) { actions.slots().filter { saving.not() || !it.isAuto } }
    // When each slot was saved, read off the main thread (the states are on shared storage); null while being read
    val savedTimes by produceState<Map<Int, Long>?>(null, slots) {
        value = withContext(Dispatchers.IO) { slots.filter { it.exists }.associate { it.index to it.savedAt } }
    }
    val savedText = stringResource(R.string.game_state_saved)
    val loadedText = stringResource(R.string.game_state_loaded)
    val failedText = stringResource(R.string.game_state_failed)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 2.dp),
    ) {
        itemsIndexed(slots, key = { _, slot -> slot.index }) { index, slot ->
            val savedAt = savedTimes?.get(slot.index)
            val enabled = saving || savedAt != null
            SlotTile(
                slot = slot,
                savedAt = savedAt,
                known = savedTimes != null,
                revision = revision,
                enabled = enabled,
                modifier = if (index == 0) Modifier.focusRequester(focus) else Modifier,
            ) {
                if (busy || !enabled) return@SlotTile
                busy = true
                scope.launch {
                    val ok = if (saving) actions.onSave(slot) else actions.onLoad(slot)
                    busy = false
                    actions.onMessage(if (!ok) failedText else if (saving) savedText else loadedText)
                    if (ok && !saving) {
                        actions.onResume()
                    } else {
                        revision++
                        if (ok) onBack()
                    }
                }
            }
        }
    }
}

@Composable
internal fun SlotTile(slot: StateSlot, savedAt: Long?, known: Boolean, revision: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val context = LocalContext.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val thumbnail by produceState<ImageBitmap?>(null, slot.thumbnailFile, revision) {
        value = withContext(Dispatchers.IO) {
            slot.thumbnailFile.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }
        }
    }
    val name = if (slot.isAuto) stringResource(R.string.game_state_auto, slot.index) else stringResource(R.string.game_state_slot, slot.index)
    val time = when {
        savedAt != null -> {
            val date = Date(savedAt)
            "${DateFormat.getDateFormat(context).format(date)} ${DateFormat.getTimeFormat(context).format(date)}"
        }
        known -> stringResource(R.string.game_state_empty)
        else -> ""
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(menuBackground(focused))
            .border(1.5.dp, menuBorder(focused), RoundedCornerShape(10.dp))
            .menuClickable(interaction, onClick)
            .padding(5.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black),
        ) {
            val image = thumbnail
            if (image != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("—", color = Color.Gray)
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            name,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.45f),
        )
        Text(time, fontSize = 10.sp, color = colors.onSurface.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
