package com.github.mytv.box.ui.live

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.Navigator

/** 直播频道表（设计稿 S12）与节目单网格（S13）。全屏直播播放页登记在 ui/player 的 playerEntries 里。 */
fun EntryProviderScope<NavKey>.liveEntries(container: AppContainer, nav: Navigator) {
    entry<LiveRoute> { LiveScreen(container, nav::open) }
    entry<EpgGuideRoute> { EpgGuideScreen(container, it, nav::back, nav::open) }
}
