package com.mytv.box.ui.mine

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.ui.navigation.AboutRoute
import com.mytv.box.ui.navigation.AppearanceRoute
import com.mytv.box.ui.navigation.LicenseTextRoute
import com.mytv.box.ui.navigation.LicensesRoute
import com.mytv.box.ui.navigation.MineRoute
import com.mytv.box.ui.navigation.Navigator

/** 我的、设置、关于、开源许可（设计稿 S14 / S18 / S22 / S23）。 */
fun EntryProviderScope<NavKey>.mineEntries(container: AppContainer, nav: Navigator) {
    entry<MineRoute> { MineScreen(container, nav::open) }
    entry<AppearanceRoute> { AppearanceScreen(container, nav::back) }
    entry<AboutRoute> { AboutScreen(container, nav::open, nav::back) }
    entry<LicensesRoute> { LicensesScreen(nav::open, nav::back) }
    entry<LicenseTextRoute> { LicenseTextScreen(it, nav::back) }
}
