package com.github.mytv.box.ui.sync

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.navigation.SyncRoute
import kotlinx.serialization.Serializable

/** 填写或更换同步账号。[kind] = webdav / gist / gitee；空 = 先选同步方式。 */
@Serializable
data class SyncAccountRoute(val kind: String = "") : NavKey

/** 处理同步冲突。 */
@Serializable
data object SyncConflictsRoute : NavKey

/** 电视：用手机扫码设置同步。 */
@Serializable
data object SyncTvSetupRoute : NavKey

/** 同步（设计稿 S23）：设置 › 数据 › 同步。 */
fun EntryProviderScope<NavKey>.syncEntries(container: AppContainer, nav: Navigator) {
    entry<SyncRoute> { SyncScreen(container, nav) }
    entry<SyncAccountRoute> { SyncAccountScreen(container, nav, it.kind) }
    entry<SyncConflictsRoute> { SyncConflictScreen(container, nav) }
    entry<SyncTvSetupRoute> { SyncTvSetupScreen(container, nav) }
}
