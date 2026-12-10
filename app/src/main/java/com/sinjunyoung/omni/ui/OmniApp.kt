package com.sinjunyoung.omni.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.sinjunyoung.omni.core.CoreRegistry
import com.sinjunyoung.omni.core.CoreSource
import com.sinjunyoung.omni.core.GameSystem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OmniApp() {
    Scaffold(topBar = { TopAppBar(title = { Text("Omni") }) }) { padding ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
            items(GameSystem.entries) { system ->
                val core = CoreRegistry.defaultFor(system)
                ListItem(
                    headlineContent = { Text(system.displayName) },
                    supportingContent = {
                        Column {
                            Text(core?.displayName ?: "-")
                            Text(
                                when (core?.source) {
                                    is CoreSource.Libretro -> "libretro"
                                    is CoreSource.Bundled -> "bundled"
                                    null -> ""
                                }
                            )
                        }
                    },
                )
            }
        }
    }
}
