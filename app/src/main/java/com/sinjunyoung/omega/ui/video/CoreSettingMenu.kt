package com.sinjunyoung.omega.ui.video

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.sinjunyoung.omega.R
import com.sinjunyoung.omega.coresetting.AutoSaveNotice
import com.sinjunyoung.omega.coresetting.CoreSetting
import com.sinjunyoung.omega.coresetting.CoreSettingsStore
import com.sinjunyoung.omega.coresetting.SettingChoice
import com.sinjunyoung.omega.coresetting.SettingEnv
import com.sinjunyoung.omega.scope.SettingScope
import com.sinjunyoung.omega.ui.home.MenuAction

@Composable
fun settingChoiceLabel(choice: SettingChoice): String = choice.text ?: stringResource(choice.labelRes)

@Composable
fun coreSettingValueLabel(choices: List<SettingChoice>, value: String): String =
    choices.firstOrNull { it.value == value }?.let { settingChoiceLabel(it) } ?: value

@Composable
fun coreSettingMenuLabel(store: CoreSettingsStore, scope: SettingScope, setting: CoreSetting, env: SettingEnv?): String {
    val resolved = store.resolve(scope, setting)
    return stringResource(setting.titleRes) + ": " + coreSettingValueLabel(setting.choices(env), resolved.value) + source(resolved)
}

@Composable
fun coreSettingChoiceActions(
    store: CoreSettingsStore,
    scope: SettingScope,
    setting: CoreSetting,
    env: SettingEnv?,
    onDone: () -> Unit,
): List<MenuAction> {
    val context = LocalContext.current
    val choices = setting.choices(env)
    val own = store.own(scope, setting)
    val inherited = store.inherited(scope, setting)
    return buildList {
        if (scope != SettingScope.Global) {
            add(
                MenuAction(mark(own == null) + stringResource(R.string.video_inherit_from, owner(inherited), coreSettingValueLabel(choices, inherited.value))) {
                    store.set(scope, setting, null)
                    onDone()
                },
            )
        }
        for (choice in choices) {
            add(
                MenuAction(mark(own == choice.value || (scope == SettingScope.Global && own == null && inherited.value == choice.value)) + settingChoiceLabel(choice)) {
                    store.set(scope, setting, choice.value)
                    AutoSaveNotice.onChanged(context, setting, choice.value)
                    onDone()
                },
            )
        }
    }
}
