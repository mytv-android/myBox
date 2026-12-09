package com.mytv.box.ui.mine

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.navigation.LicenseTextRoute
import com.mytv.box.ui.navigation.LicensesRoute
import com.mytv.box.ui.navigation.MineRoute
import com.mytv.box.ui.navigation.Navigator

/** 我的、开源许可（设计稿 S14 / S22）。设置、外观、关于在 ui/settings。 */
fun EntryProviderScope<NavKey>.mineEntries(container: AppContainer, nav: Navigator) {
    entry<MineRoute> { MineScreen(container, nav::open) }
    entry<LicensesRoute> { LicensesScreen(nav::open, nav::back) }
    entry<LicenseTextRoute> { LicenseTextScreen(it, nav::back) }
}
