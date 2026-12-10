package com.github.mytv.box.ui.settings

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.navigation.AboutRoute
import com.github.mytv.box.ui.navigation.AppearanceRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.TvNavigationRoute

/** 设置（设计稿 S18）。旧的「外观」「关于」入口直接落到设置里对应的分组。 */
fun EntryProviderScope<NavKey>.settingsEntries(container: AppContainer, nav: Navigator) {
    entry<SettingsRoute> { SettingsScreen(container, it, nav) }
    entry<AppearanceRoute> { SettingsScreen(container, SettingsRoute(SettingsGroup.Appearance.id), nav) }
    entry<TvNavigationRoute> { TvNavigationScreen(container, nav::back) }
    entry<AboutRoute> { SettingsScreen(container, SettingsRoute(SettingsGroup.About.id), nav) }
}
