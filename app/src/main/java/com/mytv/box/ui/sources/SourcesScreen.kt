package com.mytv.box.ui.sources

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.ui.components.BackButton
import kotlinx.coroutines.launch

@Composable
fun SourcesScreen(container: AppContainer, back: () -> Unit) {
    val repo = container.sources
    val subs by repo.subscriptions.collectAsStateWithLifecycle(emptyList())
    val active by repo.activeUrl.collectAsStateWithLifecycle(null)
    val state by repo.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var adding by rememberSaveable { mutableStateOf(false) }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("配置管理") },
                navigationIcon = { BackButton(back) },
                actions = { IconButton(onClick = repo::reload) { Icon(Icons.Rounded.Refresh, "重新加载") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { adding = true }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("添加配置") })
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { StatusCard(state, container.vod::isSupported) }
            val depots = state as? ConfigState.Depots
            if (depots != null) {
                item { Text("「${depots.subscription.name}」是多仓配置，选一个仓", style = MaterialTheme.typography.titleMedium) }
                items(depots.depots, key = { it.url }) { d ->
                    Card {
                        ListItem(
                            headlineContent = { Text(d.name) },
                            supportingContent = { Text(d.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.clickable { repo.selectDepot(d) },
                        )
                    }
                }
            }
            item { Text("我的配置", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            if (subs.isEmpty()) {
                item {
                    Text(
                        "还没有添加配置。点右下角「添加配置」，填入 TVBox 格式的配置地址（json、加密或图片内嵌的都可以）。",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(subs, key = { it.url }) { sub ->
                val isActive = sub.url == active || (state as? ConfigState.Depots)?.subscription?.url == sub.url
                Card {
                    ListItem(
                        leadingContent = {
                            Icon(
                                if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.Storage, null,
                                tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        headlineContent = { Text(sub.name) },
                        supportingContent = { Text(sub.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        trailingContent = { IconButton(onClick = { removing = sub.url }) { Icon(Icons.Rounded.DeleteOutline, "删除") } },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { repo.select(sub) },
                    )
                }
            }
        }
    }

    if (adding) {
        AddDialog(
            onDismiss = { adding = false },
            onAdd = { name, url -> adding = false; scope.launch { repo.addSubscription(name, url) } },
        )
    }
    removing?.let { url ->
        val sub = subs.firstOrNull { it.url == url }
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除配置") },
            text = { Text("删除「${sub?.name ?: url}」？只是从列表里移除，不影响配置本身。") },
            confirmButton = { TextButton(onClick = { removing = null; sub?.let { scope.launch { repo.removeSubscription(it) } } }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun StatusCard(state: ConfigState, isSupported: (com.mytv.box.tvbox.Site) -> Boolean) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            when (state) {
                ConfigState.Empty -> Text("当前没有使用中的配置")
                is ConfigState.Loading -> {
                    Text("正在加载：${state.url}", maxLines = 2, overflow = TextOverflow.Ellipsis)
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
                is ConfigState.Failed -> {
                    Text("加载失败", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                    Text(state.message, style = MaterialTheme.typography.bodySmall)
                }
                is ConfigState.Depots -> Text("等待选择仓库（共 ${state.depots.size} 个）")
                is ConfigState.Ready -> {
                    val c = state.config
                    val supported = c.sites.count { it.hide != 1 && isSupported(it) }
                    Text("正在使用", style = MaterialTheme.typography.titleSmall)
                    Text(state.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "站点 ${c.sites.size} 个（当前版本可用 $supported 个）· 直播源 ${c.lives.size} 个 · 解析 ${c.parses.size} 个" +
                            if (state.fromCache) " · 离线缓存" else "",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    val valid = url.trim().let { it.startsWith("http://") || it.startsWith("https://") || it.startsWith("file://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加配置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = url, onValueChange = { url = it }, label = { Text("配置地址") }, singleLine = true,
                    placeholder = { Text("https://…") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    isError = url.isNotBlank() && !valid,
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("名称（可选）") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onAdd(name, url) }) { Text("添加并使用") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
