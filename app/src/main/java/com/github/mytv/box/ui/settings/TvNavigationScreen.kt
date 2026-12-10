package com.github.mytv.box.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.TvNavItem
import com.github.mytv.box.data.TvNavLayout
import com.github.mytv.box.ui.components.BackButton
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.launch

/** 电视侧栏的本机布局设置：上移 / 下移比拖拽更适合遥控器，所有改动立即生效。 */
@Composable
fun TvNavigationScreen(container: AppContainer, back: () -> Unit) {
    val app by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()

    fun update(transform: (List<TvNavItem>) -> List<TvNavItem>) {
        scope.launch { container.settings.updateTvNavigation(transform) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("电视侧边栏") },
                navigationIcon = { BackButton(back) },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
        ) {
            item {
                Text("用上移、下移调整顺序，用开关控制入口是否显示，改完立即生效。")
                Spacer(Modifier.height(4.dp))
                Text(
                    "只影响电视左侧栏，不改变手机和平板导航。首页和我的固定显示，保证能返回首页并重新进入设置。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
            }
            itemsIndexed(app.tvNavigation, key = { _, item -> item.destination.id }) { index, item ->
                val destination = item.destination
                Card(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    ListItem(
                        leadingContent = {
                            Text(
                                "${index + 1}",
                                Modifier.width(28.dp),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                        headlineContent = { Text(destination.label) },
                        supportingContent = {
                            Text(
                                when {
                                    !destination.canHide -> "固定显示"
                                    item.hidden -> "已从侧栏隐藏"
                                    else -> "显示在侧栏"
                                },
                            )
                        },
                        trailingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { update { TvNavLayout.move(it, destination, -1) } },
                                    enabled = index > 0,
                                    modifier = Modifier.tvFocus(CircleShape, 1.04f),
                                ) { Icon(Icons.Rounded.ArrowUpward, "上移${destination.label}") }
                                IconButton(
                                    onClick = { update { TvNavLayout.move(it, destination, 1) } },
                                    enabled = index < app.tvNavigation.lastIndex,
                                    modifier = Modifier.tvFocus(CircleShape, 1.04f),
                                ) { Icon(Icons.Rounded.ArrowDownward, "下移${destination.label}") }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = !item.hidden,
                                    onCheckedChange = { visible -> update { TvNavLayout.setHidden(it, destination, !visible) } },
                                    enabled = destination.canHide,
                                )
                            }
                        },
                    )
                }
            }
            item {
                OutlinedButton(
                    onClick = { scope.launch { container.settings.resetTvNavigation() } },
                    modifier = Modifier.padding(top = 8.dp).tvFocus(RoundedCornerShape(50)),
                ) {
                    Icon(Icons.Rounded.RestartAlt, null)
                    Spacer(Modifier.width(8.dp))
                    Text("恢复默认顺序并显示全部入口")
                }
            }
        }
    }
}
