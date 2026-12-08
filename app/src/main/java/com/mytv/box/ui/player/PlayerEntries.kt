package com.mytv.box.ui.player

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.live.LivePlayerScreen
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.UrlPlayerRoute
import com.mytv.box.ui.navigation.VodPlayerRoute

/** 播放页：点播与直链共用 [PlayerScreen]（设计稿 S10、S11）；直播全屏是 [LivePlayerScreen]（S12、S13）。 */
fun EntryProviderScope<NavKey>.playerEntries(container: AppContainer, nav: Navigator) {
    entry<VodPlayerRoute> { PlayerScreen(container, it, nav::back, nav::open) }
    entry<UrlPlayerRoute> { PlayerScreen(container, it, nav::back, nav::open) }
    entry<LivePlayerRoute> { LivePlayerScreen(container, it, nav::back, nav::open) }
}
