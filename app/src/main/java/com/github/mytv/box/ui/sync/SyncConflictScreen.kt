package com.github.mytv.box.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.sync.SyncConflictUi
import com.github.mytv.box.sync.SyncLocalData
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.SiteAvatar
import com.github.mytv.box.ui.vod.tvFocus

/**
 * 处理同步冲突（设计稿 S23「同步冲突」）：只有「一边删了、一边改了」或者两边改成了不同的值才会来这里。
 * 每一处两个按钮，没有「以后都这样」；处理一处就立即同步一次。
 */
@Composable
fun SyncConflictScreen(container: AppContainer, nav: Navigator) {
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val conflicts by sync.conflicts.collectAsStateWithLifecycle(null)
    // 点过的先藏起来，等数据库删掉它
    var resolving by remember { mutableStateOf(emptySet<String>()) }
    val list = conflicts?.filter { it.id !in resolving }

    SyncScaffold("同步冲突", nav::back) { wide ->
        if (list == null) return@SyncScaffold
        if (list.isEmpty()) {
            Done(onBack = nav::back)
            return@SyncScaffold
        }
        val noun = list.map { SyncLocalData.noun(it.section) }.distinct().singleOrNull() ?: "东西"
        Text(
            if (list.size == 1) "两台设备改了同一个$noun" else "两台设备改了同样的 ${list.size} 处",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            "其余的收藏、进度都已经合好了，只差" + (if (list.size == 1) "这一处" else "这 ${list.size} 处") +
                "。处理前不会上传${state.selfLabel}的改动。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val tv = LocalIsTv.current
        val focus = remember { FocusRequester() }
        LaunchedEffect(tv, list.firstOrNull()?.id) { if (tv) runCatching { focus.requestFocus() } }
        val onResolve: (SyncConflictUi, Boolean) -> Unit = { c, keepLocal ->
            resolving = resolving + c.id
            sync.resolveConflict(c.id, keepLocal)
        }
        if (wide) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), maxItemsInEachRow = 2) {
                list.forEachIndexed { i, c ->
                    ConflictCard(c, if (i == 0) focus else null, Modifier.weight(1f), onResolve)
                }
            }
        } else {
            list.forEachIndexed { i, c -> ConflictCard(c, if (i == 0) focus else null, Modifier.fillMaxWidth(), onResolve) }
        }
    }
}

@Composable
private fun ConflictCard(c: SyncConflictUi, focus: FocusRequester?, modifier: Modifier, onResolve: (SyncConflictUi, Boolean) -> Unit) {
    // 设计稿 S23 v0.7：每处冲突是一张玻璃卡片（电视上是实心面板）
    Column(modifier.glass(PanelShape)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SiteAvatar(c.title, c.id, size = 44.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(c.title, style = MaterialTheme.typography.titleMedium)
                    Text(c.section.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
            Side(c.localWho, c.localWhat, c.localDeleted)
            Side(c.remoteWho, c.remoteWhat, c.remoteDeleted)
            // 「保留」排第一（设计稿：保留，用电视改过的地址 / 删除）；两边都改了时这台设备的排第一
            val remoteFirst = c.localDeleted && !c.remoteDeleted
            val options = if (remoteFirst) listOf(false to c.keepRemoteLabel, true to c.keepLocalLabel) else listOf(true to c.keepLocalLabel, false to c.keepRemoteLabel)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { i, (keepLocal, label) ->
                    val deleting = label == "删除"
                    val icon = if (deleting) Icons.Rounded.Delete else Icons.Rounded.Restore
                    val m = Modifier.tvFocus(RoundedCornerShape(50)).let { if (i == 0 && focus != null) it.focusRequester(focus) else it }
                    if (i == 0) {
                        FilledTonalButton(onClick = { onResolve(c, keepLocal) }, modifier = m) {
                            Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(label)
                        }
                    } else {
                        OutlinedButton(onClick = { onResolve(c, keepLocal) }, modifier = m) {
                            Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(label)
                        }
                    }
                }
            }
        }
    }
}

/** 一边做了什么：「这台手机，20:14」「删除了这个配置」。 */
@Composable
private fun Side(who: String, what: String, deleted: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (deleted) Icons.Rounded.Delete else Icons.Rounded.Edit, null,
            tint = if (deleted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(14.dp))
        Column {
            Text(who, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(what, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun Done(onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    val tv = LocalIsTv.current
    LaunchedEffect(tv) { if (tv) runCatching { focus.requestFocus() } }
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Text("没有需要处理的冲突了", style = MaterialTheme.typography.titleMedium)
        Text("已经开始同步，这台设备的改动会一起上传。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onBack, modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50))) { Text("返回") }
    }
}
