package com.sinjunyoung.omega.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.home.focusBorder

@Composable
fun ScopeHeader(title: String, scope: SettingScope, gameTitle: String?, onBack: () -> Unit) =
    BackHeader(title = title, subtitle = scopeDescription(scope, gameTitle), onBack = onBack)

/** A settings page's top bar: back, then [title] over a one-line [subtitle]. */
@Composable
fun BackHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 4.dp),
    ) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .focusBorder(focused, corner = 24.dp)
                .clip(CircleShape)
                .pressable(interaction, onClick = onBack),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ScopeTabs(scopes: List<SettingScope>, selected: SettingScope, onSelect: (SettingScope) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        for (scope in scopes) {
            val interaction = remember(scope) { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val active = scope == selected
            val colors = MaterialTheme.colorScheme
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(40.dp)
                    .focusBorder(focused, corner = 20.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) colors.primary else colors.surfaceVariant)
                    .pressable(interaction) { onSelect(scope) }
                    .padding(horizontal = 18.dp),
            ) {
                Text(
                    scopeLabel(scope),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun scopeLabel(scope: SettingScope): String = when (scope) {
    SettingScope.Global -> stringResource(R.string.scope_global)
    is SettingScope.Platform -> stringResource(R.string.scope_platform, stringResource(scope.system.shortNameRes))
    is SettingScope.Game -> stringResource(R.string.scope_game)
}

@Composable
fun scopeDescription(scope: SettingScope, gameTitle: String?): String = when (scope) {
    SettingScope.Global -> stringResource(R.string.scope_applies_global)
    is SettingScope.Platform -> stringResource(R.string.scope_applies_platform, stringResource(scope.system.shortNameRes))
    is SettingScope.Game -> stringResource(R.string.scope_applies_game, gameTitle.orEmpty())
}
