package com.sinjunyoung.omega.ui.updates

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.sinjunyoung.omega.update.AppUpdater
import com.sinjunyoung.omega.update.ReadyApp
import com.sinjunyoung.omega.update.UpdateCenter

@Composable
fun rememberAppInstaller(): (ReadyApp) -> Unit {
    val context = LocalContext.current
    val updater = remember { AppUpdater(context) }
    var pending by remember { mutableStateOf<ReadyApp?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val ready = pending
        pending = null
        if (ready != null && updater.canInstall()) {
            UpdateCenter.install(context, ready)
        }
    }
    return { ready ->
        if (updater.canInstall()) {
            UpdateCenter.install(context, ready)
        } else {
            pending = ready
            permission.launch(updater.permissionIntent())
        }
    }
}
