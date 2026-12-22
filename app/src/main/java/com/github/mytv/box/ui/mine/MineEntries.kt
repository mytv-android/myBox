package com.github.mytv.box.ui.mine

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.harness.HarnessScreen
import com.github.mytv.box.ui.navigation.HarnessRoute
import com.github.mytv.box.ui.navigation.LicenseTextRoute
import com.github.mytv.box.ui.navigation.LicensesRoute
import com.github.mytv.box.ui.navigation.MineRoute
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.NetdiskRoute
import com.github.mytv.box.ui.navigation.SourceSettingsRoute
import com.github.mytv.box.ui.netdisk.NetdiskScreen

/** 我的、我的 › 片源、网盘与配置中心、开源许可（设计稿 S14 / S04 / S22）。设置、外观、关于在 ui/settings。 */
fun EntryProviderScope<NavKey>.mineEntries(container: AppContainer, nav: Navigator) {
    entry<MineRoute> { MineScreen(container, nav::open, nav::switchTo) }
    entry<SourceSettingsRoute> { SourceSettingsScreen(container, nav::open, nav::switchTo, nav::back) }
    entry<NetdiskRoute> { NetdiskScreen(container, nav::back) }
    entry<LicensesRoute> { LicensesScreen(nav::open, nav::back) }
    entry<LicenseTextRoute> { LicenseTextScreen(it, nav::back) }
    entry<HarnessRoute> { HarnessScreen(container, nav::open, nav::back) }
}
