package com.github.mytv.box.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.ui.vod.StorageAccess
import com.github.mytv.box.ui.vod.rememberStorageAccess
import com.github.mytv.box.ui.vod.tvFocus

/**
 * 站点没有给出播放列表。
 *
 * 爬虫站点里的网盘线路，登录信息存在共享存储的 `TVBox/` 目录：读不到（没有存储权限）或者还没登录时，
 * 爬虫直接把这些线路去掉，返回的就是空列表。把原因和入口摆出来，授权后自动重新加载。
 */
@Composable
internal fun NoEpisodes(spiderSite: Boolean, onReload: () -> Unit, modifier: Modifier = Modifier) {
    val storage = rememberStorageAccess(onGranted = onReload)
    val askStorage = spiderSite && canAskStorage(storage)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(noEpisodesText(spiderSite, askStorage), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (askStorage) {
            storage.manualHint?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (spiderSite) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (askStorage) Button(storage.request, Modifier.tvFocus(RoundedCornerShape(50))) { Text("授予存储权限") }
                OutlinedButton(onReload, Modifier.tvFocus(RoundedCornerShape(50))) { Text("重新加载") }
            }
        }
    }
}

private fun canAskStorage(storage: StorageAccess): Boolean =
    !storage.granted && storage.grant !is LocalFileAccess.StorageGrant.PickerOnly

internal fun noEpisodesText(spiderSite: Boolean, needsStorage: Boolean): String = when {
    !spiderSite -> "站点没有给出播放列表。可以试试换源。"
    needsStorage -> "站点没有给出播放列表。网盘类站点的登录信息存在共享存储的 TVBox 目录里，myBox 还没有存储权限，读不到就不会显示选集。"
    else -> "站点没有给出播放列表。网盘类站点要先登录对应的网盘账号（站点列表里的「配置中心」，或「我的 › 网盘与配置中心」），登录后点「重新加载」；其它站点可以试试换源。"
}
