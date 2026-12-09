package com.mytv.box.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.mytv.box.AppContainer
import com.mytv.box.ui.home.vodEntries
import com.mytv.box.ui.library.libraryEntries
import com.mytv.box.ui.live.liveEntries
import com.mytv.box.ui.mine.mineEntries
import com.mytv.box.ui.navigation.HomeRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.MineRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.player.playerEntries
import com.mytv.box.ui.remote.RemoteOverlay
import com.mytv.box.ui.remote.remoteEntries
import com.mytv.box.ui.scan.scanEntries
import com.mytv.box.update.UpdateUiState

private data class TopLevel(val key: NavKey, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TOP_LEVEL = listOf(
    TopLevel(HomeRoute, "首页", Icons.Outlined.Home, Icons.Rounded.Home),
    TopLevel(LiveRoute, "直播", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv),
    TopLevel(SearchRoute, "搜索", Icons.Outlined.Search, Icons.Rounded.Search),
    TopLevel(LibraryRoute, "媒体库", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    TopLevel(MineRoute, "我的", Icons.Outlined.Person, Icons.Rounded.Person),
)

@Composable
fun MyBoxApp(container: AppContainer) {
    val backStack = rememberNavBackStack(HomeRoute)
    val nav = remember(backStack) { Navigator(backStack) }
    val top = backStack.lastOrNull()
    val currentTop = backStack.lastOrNull { k -> TOP_LEVEL.any { it.key == k } } ?: HomeRoute
    val update by container.updates.state.collectAsStateWithLifecycle()
    val hasUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall

    // 只有一级页面显示导航；详情、播放、设置子页都是全宽
    val layoutType = if (TOP_LEVEL.any { it.key == top }) {
        NavigationSuiteScaffoldDefaults.navigationSuiteType(currentWindowAdaptiveInfo())
    } else {
        NavigationSuiteType.None
    }

    NavigationSuiteScaffold(
        layoutType = layoutType,
        navigationSuiteItems = {
            TOP_LEVEL.forEach { t ->
                val selected = t.key == currentTop
                item(
                    selected = selected,
                    onClick = { nav.switchTo(t.key) },
                    icon = {
                        if (t.key == MineRoute && hasUpdate) {
                            BadgedBox(badge = { Badge() }) { Icon(if (selected) t.selectedIcon else t.icon, null) }
                        } else {
                            Icon(if (selected) t.selectedIcon else t.icon, null)
                        }
                    },
                    label = { Text(t.label) },
                )
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = backStack,
                onBack = nav::back,
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                // 每个功能在自己的包里登记页面（xxxEntries），这里只负责串起来
                entryProvider = entryProvider {
                    vodEntries(container, nav)
                    liveEntries(container, nav)
                    playerEntries(container, nav)
                    libraryEntries(container, nav)
                    mineEntries(container, nav)
                    remoteEntries(container, nav)
                    scanEntries(container, nav)
                },
            )
            // 推送卡片、换配置确认、剪贴板提示、推送要求的跳转（设计稿 S17）
            RemoteOverlay(container, nav)
        }
    }
}
