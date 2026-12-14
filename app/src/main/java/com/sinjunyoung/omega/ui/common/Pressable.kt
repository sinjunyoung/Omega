package com.sinjunyoung.omega.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type

fun Modifier.pressable(interaction: MutableInteractionSource, enabled: Boolean = true, onClick: () -> Unit): Modifier =
    onKeyEvent { event ->
        val confirm = event.key == Key.ButtonA || event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        if (confirm && enabled && event.type == KeyEventType.KeyUp) {
            onClick()
        }
        confirm
    }
        .focusable(interactionSource = interaction)
        .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
