package com.mytv.box.ui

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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.mytv.box.AppContainer
import com.mytv.box.ui.detail.DetailScreen
import com.mytv.box.ui.home.HomeScreen
import com.mytv.box.ui.library.LibraryScreen
import com.mytv.box.ui.live.LiveScreen
import com.mytv.box.ui.mine.AboutScreen
import com.mytv.box.ui.mine.AppearanceScreen
import com.mytv.box.ui.mine.LicenseTextScreen
import com.mytv.box.ui.mine.LicensesScreen
import com.mytv.box.ui.mine.MineScreen
import com.mytv.box.ui.navigation.AboutRoute
import com.mytv.box.ui.navigation.AppearanceRoute
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.HomeRoute
import com.mytv.box.ui.navigation.LibraryRoute
import com.mytv.box.ui.navigation.LicenseTextRoute
import com.mytv.box.ui.navigation.LicensesRoute
import com.mytv.box.ui.navigation.LiveRoute
import com.mytv.box.ui.navigation.MineRoute
import com.mytv.box.ui.navigation.PlayerRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.player.PlayerScreen
import com.mytv.box.ui.search.SearchScreen
import com.mytv.box.ui.sources.SourcesScreen
import com.mytv.box.update.UpdateUiState

private data class TopLevel(val key: NavKey, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val TOP_LEVEL = listOf(
    TopLevel(HomeRoute, "首页", Icons.Outlined.Home, Icons.Rounded.Home),
    TopLevel(LiveRoute, "直播", Icons.Outlined.LiveTv, Icons.Rounded.LiveTv),
    TopLevel(SearchRoute, "搜索", Icons.Outlined.Search, Icons.Rounded.Search),
    TopLevel(LibraryRoute, "媒体库", Icons.Outlined.VideoLibrary, Icons.Rounded.VideoLibrary),
    TopLevel(MineRoute, "我的", Icons.Outlined.Person, Icons.Rounded.Person),
)

/** 切一级页面：返回栈收成「首页 → 目标页」，从任何一级页面按返回都先回首页，再退出（设计稿 2.7）。 */
private fun NavBackStack<NavKey>.switchTo(key: NavKey) {
    if (lastOrNull() == key) return
    clear()
    add(HomeRoute)
    if (key != HomeRoute) add(key)
}

@Composable
fun MyBoxApp(container: AppContainer) {
    val backStack = rememberNavBackStack(HomeRoute)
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
                    onClick = { backStack.switchTo(t.key) },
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
        NavDisplay(
            backStack = backStack,
            onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = entryProvider {
                val open: (NavKey) -> Unit = { backStack.add(it) }
                val back: () -> Unit = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }
                entry<HomeRoute> { HomeScreen(container, open) }
                entry<LiveRoute> { LiveScreen(container, open) }
                entry<SearchRoute> { SearchScreen(container, open) }
                entry<LibraryRoute> { LibraryScreen() }
                entry<MineRoute> { MineScreen(container, open) }
                entry<DetailRoute> { DetailScreen(container, it, open, back) }
                entry<PlayerRoute> { PlayerScreen(container, it, back) }
                entry<SourcesRoute> { SourcesScreen(container, back) }
                entry<AppearanceRoute> { AppearanceScreen(container, back) }
                entry<AboutRoute> { AboutScreen(container, open, back) }
                entry<LicensesRoute> { LicensesScreen(open, back) }
                entry<LicenseTextRoute> { LicenseTextScreen(it, back) }
            },
        )
    }
}
