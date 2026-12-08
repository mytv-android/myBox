package com.mytv.box.ui.player

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.navigation.VodPlayerRoute

/** 播放页：点播 / 直链 / 直播三种入口共用一个播放器（设计稿 S10–S13）。 */
fun EntryProviderScope<NavKey>.playerEntries(container: AppContainer, nav: Navigator) {
    entry<VodPlayerRoute> { PlayerScreen(container, it, nav::back) }
    entry<UrlPlayerRoute> { PlayerScreen(container, it, nav::back) }
    entry<LivePlayerRoute> { PlayerScreen(container, it, nav::back) }
}
