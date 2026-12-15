package com.sinjunyoung.omega.ui.common

import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale

@Composable
fun MenuSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    Switch(checked = checked, onCheckedChange = null, modifier = modifier.scale(0.8f))
}
