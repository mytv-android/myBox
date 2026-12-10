package com.github.mytv.box.ui.player

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.navigation3.runtime.EntryProviderScope
import kotlinx.coroutines.flow.filter
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.live.LivePlayerScreen
import com.github.mytv.box.ui.navigation.LivePlayerRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.UrlPlayerRoute
import com.github.mytv.box.ui.navigation.VodPlayerRoute

/** 自动换源：这个播放页播不了时换到推荐的同名片源，并提示换到了哪里（设计稿 S18）。 */
@Composable
private fun AutoChangeEffect(container: AppContainer, route: VodPlayerRoute, nav: Navigator) {
    val context = LocalContext.current
    LaunchedEffect(route) {
        container.autoChange.filter { it.from == route }.collect { change ->
            Toast.makeText(context, change.message, Toast.LENGTH_LONG).show()
            nav.replace(change.to)
        }
    }
}

/** 播放页：点播与直链共用 [PlayerScreen]（设计稿 S10、S11）；直播全屏是 [LivePlayerScreen]（S12、S13）。 */
fun EntryProviderScope<NavKey>.playerEntries(container: AppContainer, nav: Navigator) {
    entry<VodPlayerRoute> { route ->
        AutoChangeEffect(container, route, nav)
        PlayerScreen(container, route, nav::back, nav::open, replace = nav::replace)
    }
    entry<UrlPlayerRoute> { PlayerScreen(container, it, nav::back, nav::open) }
    entry<LivePlayerRoute> { LivePlayerScreen(container, it, nav::back, nav::open) }
}
