package com.github.mytv.box.ui.extensions

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.navigation.ConfluxInstanceRoute
import com.github.mytv.box.ui.navigation.ConfluxPackageRoute
import com.github.mytv.box.ui.navigation.ConfluxParamsRoute
import com.github.mytv.box.ui.navigation.ConfluxRoute
import com.github.mytv.box.ui.navigation.Navigator

/** Conflux 扩展管理：扩展包列表、包详情、widget 实例与 search 参数。 */
fun EntryProviderScope<NavKey>.confluxEntries(container: AppContainer, nav: Navigator) {
    entry<ConfluxRoute> { ConfluxScreen(container, nav::open, nav::back) }
    entry<ConfluxPackageRoute> { ConfluxPackageScreen(container, it.packageId, nav::open, nav::back) }
    entry<ConfluxInstanceRoute> { ConfluxInstanceScreen(container, it, nav::back) }
    entry<ConfluxParamsRoute> { ConfluxParamsScreen(container, it, nav::back) }
}
