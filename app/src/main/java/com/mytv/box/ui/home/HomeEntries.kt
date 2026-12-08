package com.mytv.box.ui.home

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.detail.DetailScreen
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.HomeRoute
import com.mytv.box.ui.navigation.Navigator
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.SearchRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.ui.search.SearchScreen
import com.mytv.box.ui.sources.SourcesScreen

/** 点播相关页面：首页、搜索、详情、源中心（设计稿 S02–S09）。 */
fun EntryProviderScope<NavKey>.vodEntries(container: AppContainer, nav: Navigator) {
    entry<HomeRoute> { HomeScreen(container, nav::open) }
    entry<SearchRoute> { SearchScreen(container, nav::open) }
    entry<SearchQueryRoute> { SearchScreen(container, nav::open, initialKeyword = it.keyword, back = nav::back) }
    entry<DetailRoute> { DetailScreen(container, it, nav::open, nav::back) }
    entry<SourcesRoute> { SourcesScreen(container, nav::back) }
}
