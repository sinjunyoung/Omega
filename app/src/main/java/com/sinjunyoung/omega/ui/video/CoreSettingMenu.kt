package com.sinjunyoung.omega.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.home.MenuAction

@Composable
fun coreSettingValueLabel(setting: CoreSetting, value: String): String =
    setting.choice(value)?.let { stringResource(it.labelRes) } ?: value

@Composable
fun coreSettingMenuLabel(store: CoreSettingsStore, scope: SettingScope, setting: CoreSetting): String {
    val resolved = store.resolve(scope, setting)
    return stringResource(setting.titleRes) + ": " + coreSettingValueLabel(setting, resolved.value) + source(resolved)
}

@Composable
fun coreSettingChoiceActions(store: CoreSettingsStore, scope: SettingScope, setting: CoreSetting, onDone: () -> Unit): List<MenuAction> {
    val own = store.own(scope, setting)
    val inherited = store.inherited(scope, setting)
    return buildList {
        add(
            MenuAction(mark(own == null) + stringResource(R.string.video_inherit_from, owner(inherited), coreSettingValueLabel(setting, inherited.value))) {
                store.set(scope, setting, null)
                onDone()
            },
        )
        for (choice in setting.choices) {
            add(
                MenuAction(mark(own == choice.value) + stringResource(choice.labelRes)) {
                    store.set(scope, setting, choice.value)
                    onDone()
                },
            )
        }
    }
}
