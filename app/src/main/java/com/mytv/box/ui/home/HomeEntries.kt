package com.mytv.box.ui.home

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.detail.DetailScreen
import com.mytv.box.ui.discover.DiscoverScreen
import com.mytv.box.ui.navigation.AddSourceRoute
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.DiscoverRoute
import com.mytv.box.ui.navigation.DownloadsRoute
import com.mytv.box.ui.navigation.FavoritesRoute
import com.mytv.box.ui.navigation.HistoryRoute
import com.mytv.box.ui.navigation.LocalDataRoute
import com.mytv.box.ui.navigation.HomeRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.scan.QrScanRoute
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.records.DownloadsScreen
import com.mytv.box.ui.records.FavoritesScreen
import com.mytv.box.ui.records.HistoryScreen
import com.mytv.box.ui.records.LocalDataScreen
import com.mytv.box.ui.search.SearchScreen
import com.mytv.box.ui.sources.ConfigDetailScreen
import com.mytv.box.ui.sources.RawConfigScreen
import com.mytv.box.ui.sources.SourcesScreen
import com.mytv.box.ui.vod.AddSourceScreen
import com.mytv.box.ui.vod.ConfigDetailRoute
import com.mytv.box.ui.vod.FolderRoute
import com.mytv.box.ui.vod.FolderScreen
import com.mytv.box.ui.vod.RawConfigRoute

/** 点播相关页面：首页、搜索、详情、源中心、记录（设计稿 S01–S09、S14）。 */
fun EntryProviderScope<NavKey>.vodEntries(container: AppContainer, nav: Navigator) {
    entry<HomeRoute> { HomeScreen(container, nav::open) }
    entry<DiscoverRoute> { DiscoverScreen(container, nav::open, nav::back, initialQuery = it.query) }
    entry<SearchRoute> { SearchScreen(container, nav::open) }
    entry<SearchQueryRoute> { SearchScreen(container, nav::open, initialKeyword = it.keyword, back = nav::back) }
    entry<DetailRoute> { DetailScreen(container, it, nav::open, nav::back) }
    entry<SourcesRoute> { SourcesScreen(container, nav::open, nav::back) }
    entry<AddSourceRoute> { AddSourceScreen(container, it.url, nav::back, onScan = { nav.open(QrScanRoute) }) }
    entry<FolderRoute> { FolderScreen(container, it, nav::open, nav::back) }
    entry<ConfigDetailRoute> { ConfigDetailScreen(container, it, nav::open, nav::back) }
    entry<RawConfigRoute> { RawConfigScreen(container, it, nav::back) }
    entry<HistoryRoute> { HistoryScreen(container, nav::open, nav::back) }
    entry<FavoritesRoute> { FavoritesScreen(container, it.followOnly, nav::open, nav::back) }
    entry<DownloadsRoute> { DownloadsScreen(container, nav::open, nav::back) }
    entry<LocalDataRoute> { LocalDataScreen(container, nav::back) }
}
