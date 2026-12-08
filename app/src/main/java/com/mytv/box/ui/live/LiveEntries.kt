package com.mytv.box.ui.live

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.Navigator

/** 直播频道表（设计稿 S12 / S13）。 */
fun EntryProviderScope<NavKey>.liveEntries(container: AppContainer, nav: Navigator) {
    entry<LiveRoute> { LiveScreen(container, nav::open) }
}
