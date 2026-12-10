package com.github.mytv.box.ui.remote

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.theme.LocalIsTv

/** 「我的」里的远程管理入口（设计稿 S19）：管理地址、附近的电视（手机）、最近收到、正在投屏。 */
@Composable
fun RemoteMineSection(container: AppContainer, open: (NavKey) -> Unit) {
    val hub = container.remote
    val isTv = LocalIsTv.current
    val address by hub.address.collectAsStateWithLifecycle(null)
    val config by hub.config.collectAsStateWithLifecycle()
    val received by hub.settings.received.collectAsStateWithLifecycle(emptyList())
    val dlna by hub.cast.dlna.collectAsStateWithLifecycle()
    val arrow: @Composable () -> Unit = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) }
    Card {
        InfoRow(
            if (isTv) "手机遥控与推送" else "远程管理",
            when {
                address == null -> "没有连接 Wi-Fi"
                !config.lanAccess -> "局域网访问已关闭"
                else -> "手机浏览器打开 $address"
            },
            Icons.Rounded.SettingsRemote, trailing = arrow,
        ) { open(RemoteManageRoute) }
        if (!isTv) {
            InfoRow("附近的电视", "遥控电视，推送片子、配置和搜索词", Icons.Rounded.Devices, trailing = arrow) { open(NearbyTvsRoute()) }
        }
        InfoRow("最近收到", received.firstOrNull()?.text ?: "还没有收到过推送", Icons.Rounded.Inbox, trailing = arrow) { open(ReceivedLogRoute) }
        dlna?.let { c ->
            InfoRow("正在投屏", "${c.title} · ${c.device.friendlyName}", Icons.Rounded.CastConnected, trailing = arrow) { open(CastControlRoute) }
        }
    }
}
