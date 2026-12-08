package com.mytv.box.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

private data class Planned(val icon: ImageVector, val title: String, val detail: String)

private val PLANNED = listOf(
    Planned(Icons.Rounded.Dns, "Emby / Jellyfin", "登录服务器，按服务器的媒体库浏览、续播，播放进度回写服务器（设计稿 S10）"),
    Planned(Icons.Rounded.FolderShared, "SMB / Samba 共享", "直接浏览 NAS 和电脑上的共享文件夹（设计稿 S20）"),
    Planned(Icons.Rounded.Cloud, "WebDAV 网盘", "Alist、坚果云等 WebDAV 服务（设计稿 S11）"),
    Planned(Icons.Rounded.Movie, "刮削成影视库", "按文件名识别影片，从 TMDB 取海报和简介，整理成海报墙（设计稿 S21）"),
)

/** 媒体库：本地与私有服务器的视频。第一版先把入口和规划摆出来，功能按设计稿顺序逐个接入。 */
@Composable
fun LibraryScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text("媒体库") }) }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "媒体库还在开发中。下面这些来源会按设计稿逐个接入，接入后在这里添加服务器或共享文件夹。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(PLANNED) { p ->
                Card {
                    ListItem(
                        leadingContent = { Icon(p.icon, null, tint = MaterialTheme.colorScheme.primary) },
                        headlineContent = { Text(p.title) },
                        supportingContent = { Text(p.detail) },
                        trailingContent = { Text("开发中", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}
