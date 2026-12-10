package com.github.mytv.box.ui.remote

import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.remote.control.RemoteClient
import com.github.mytv.box.ui.cast.CastControlScreen
import com.github.mytv.box.ui.navigation.Navigator
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 投屏与远程管理的页面（设计稿 S17 / S19）。设置页（S18）要链到「远程管理」时用 [RemoteManageRoute]。
// ---------------------------------------------------------------------------------------------

/** 远程管理：地址与二维码、局域网开关、确认开关、DLNA 渲染器、本机名称、最近收到（电视上的主页面，手机也能用）。 */
@Serializable data object RemoteManageRoute : NavKey

/** 「最近收到」全部记录。 */
@Serializable data object ReceivedLogRoute : NavKey

/** 手机上的「附近的电视」：扫描局域网里开着管理服务的 TVBox 类应用。[pushUrl] 非空时点一台就把这个链接推过去（剪贴板）。 */
@Serializable data class NearbyTvsRoute(val pushUrl: String? = null) : NavKey

/** 手机遥控电视：遥控 / 推送两页（[tab] 0 = 遥控，1 = 推送）。 */
@Serializable
data class RemoteControlRoute(
    val host: String,
    val port: Int = RemoteClient.DEFAULT_PORT,
    val name: String? = null,
    val tab: Int = 0,
) : NavKey

/** DLNA 投放的控制页（播放、暂停、拖进度、音量、停止投放）。 */
@Serializable data object CastControlRoute : NavKey

fun EntryProviderScope<NavKey>.remoteEntries(container: AppContainer, nav: Navigator) {
    entry<RemoteManageRoute> { RemoteManageScreen(container, nav::open, nav::back) }
    entry<ReceivedLogRoute> { ReceivedLogScreen(container, nav::back) }
    entry<NearbyTvsRoute> { NearbyTvsScreen(container, it, nav::open, nav::back) }
    entry<RemoteControlRoute> { RemoteControlScreen(container, it, nav::open, nav::back) }
    entry<CastControlRoute> { CastControlScreen(container, nav::back) }
}
