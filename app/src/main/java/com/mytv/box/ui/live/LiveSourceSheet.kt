package com.mytv.box.ui.live

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mytv.box.ui.theme.LocalIsTv

/**
 * 直播换源面板（设计稿 S04 风格，直播 tab）：列出所有直播源，点一下切过去；
 * 顶部可以切到「点播」tab 打开点播换源（同一个换源入口，两个内容类型分开）。
 */
@Composable
fun LiveSourceSheet(
    ui: LiveUi,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    onManage: () -> Unit,
    onAdd: () -> Unit,
    onSwitchVod: () -> Unit,
) {
    val tv = LocalIsTv.current
    val content: @Composable () -> Unit = {
        var tab by remember { mutableStateOf(0) }
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (tv) 1f else 0.9f)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("切换源", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (tv) IconButton(onDismiss) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "关闭") }
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(tab == 1, { tab = 1 }, label = { Text("点播") }, leadingIcon = { Icon(Icons.Rounded.VideoLibrary, null, Modifier.size(18.dp)) }) }
                item { FilterChip(tab == 0, { tab = 0 }, label = { Text("直播") }, leadingIcon = { Icon(Icons.Rounded.LiveTv, null, Modifier.size(18.dp)) }) }
            }
            if (tab == 1) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("点播源在同一个换源面板里管理。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { onDismiss(); onSwitchVod() }) {
                        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp))
                        Text(" 打开点播换源")
                    }
                }
                return@Column
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(ui.lives, key = { it.index }) { item ->
                    val current = item.index == ui.liveIndex
                    val shape = RoundedCornerShape(14.dp)
                    Surface(
                        onClick = { onSelect(item.index) }, shape = shape,
                        color = if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    ) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.LiveTv, null, Modifier.size(22.dp))
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(
                                    item.live.name.ifBlank { "直播 ${item.index + 1}" },
                                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    liveUrlLabel(item.live.url).takeIf { it != "（地址未识别）" } ?: "内置 / 爬虫",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (current) Icon(Icons.Rounded.CheckCircle, "正在使用", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (ui.lives.isEmpty()) item {
                    Text("还没有直播源", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onDismiss(); onManage() }) { Text("管理订阅") }
                TextButton(onClick = { onDismiss(); onAdd() }) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Text(" 添加直播地址")
                }
            }
            if (!tv) Spacer(Modifier.height(8.dp))
        }
    }
    if (tv) {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.CenterEnd) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.width(480.dp).fillMaxHeight()) { content() }
            }
        }
    } else {
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) { content() }
    }
}
