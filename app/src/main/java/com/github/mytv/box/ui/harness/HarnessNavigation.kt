package com.github.mytv.box.ui.harness

import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.harness.HarnessOpenTargets
import com.github.mytv.box.ui.navigation.ConfluxRoute
import com.github.mytv.box.ui.navigation.DetailRoute
import com.github.mytv.box.ui.navigation.DiscoverRoute
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.FavoritesRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.HistoryRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.MineRoute
import com.github.mytv.box.ui.navigation.NetdiskRoute
import com.github.mytv.box.ui.navigation.SearchRoute
import com.github.mytv.box.ui.navigation.SettingsRoute
import com.github.mytv.box.ui.navigation.SourcesRoute

/** 把工具返回的白名单目标变成应用内跳转；只认 HarnessOpenTargets 校验过的形状。 */
fun openHarnessTarget(open: (NavKey) -> Unit, rawTarget: String) {
    val (target, _) = HarnessOpenTargets.canonical(rawTarget) ?: return
    when {
        target == "home" -> open(HomeRoute)
        target == "live" -> open(LiveRoute)
        target == "search" -> open(SearchRoute)
        target == "discover" -> open(DiscoverRoute())
        target == "library" -> open(LibraryRoute)
        target == "mine" -> open(MineRoute)
        target == "sources" -> open(SourcesRoute)
        target == "history" -> open(HistoryRoute)
        target == "favorites" -> open(FavoritesRoute())
        target == "follows" -> open(FavoritesRoute(followOnly = true))
        target == "downloads" -> open(DownloadsRoute)
        target == "feedback" -> open(FeedbackRoute)
        target == "netdisk" -> open(NetdiskRoute)
        target == "conflux" -> open(ConfluxRoute)
        target == "local_data" -> open(LocalDataRoute)
        target == "harness" -> open(HarnessRoute)
        target == "settings" -> open(SettingsRoute())
        target.startsWith("settings:") -> open(SettingsRoute(group = target.removePrefix("settings:")))
        target.startsWith("vod|") -> {
            val parts = target.split("|", limit = 4)
            if (parts.size == 4) open(DetailRoute(parts[1], parts[2], parts[3]))
        }
    }
}
