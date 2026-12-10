package com.github.mytv.box.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.component.ComponentManager
import com.github.mytv.box.component.ComponentStatus
import com.github.mytv.box.component.ComponentTask
import com.github.mytv.box.component.RuntimeComponent
import com.github.mytv.box.ui.components.GlassAlertDialog
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------------------------
// 设置 › 数据 › 运行组件（Python 运行时 / BT 引擎 / JS 引擎）与全局下载进度条。
// 组件不在安装包里：第一次用到时自动下载，也可以在这里提前下载、更新或删除。
// ---------------------------------------------------------------------------------------------

/** 设置项右侧的当前状态。 */
fun componentValue(s: ComponentStatus): String = when (val t = s.task) {
    is ComponentTask.Downloading -> if (t.total > 0) "下载中 ${t.read * 100 / t.total}%" else "下载中"
    ComponentTask.Verifying -> "校验中"
    is ComponentTask.Failed -> "下载失败"
    null -> when {
        s.installed == null -> "未下载"
        s.updateAvailable -> "有更新"
        else -> SettingsItems.formatSize(s.installed.size)
    }
}

/** 设置项的说明。 */
fun componentDescription(s: ComponentStatus): String {
    val c = s.component
    val installed = s.installed
    return when {
        installed == null -> buildString {
            append(c.usage).append("；第一次用到时自动下载")
            s.latest?.files?.values?.firstOrNull()?.size?.takeIf { it > 0 }?.let { append("（约 ").append(SettingsItems.formatSize(it)).append("）") }
        }
        s.updateAvailable -> "${c.usage}；新版 r${s.latest?.revision} 可以更新"
        else -> "${c.usage}；${installed.version.ifBlank { installed.compat }}" + if (s.loaded) "，正在使用" else ""
    }
}

/** 点组件那一行弹出的对话框：下载 / 更新 / 取消 / 删除。 */
@Composable
fun ComponentDialog(component: RuntimeComponent, ui: SettingsUiState, env: SettingsEnv, dismiss: () -> Unit) {
    val s = ui.components.firstOrNull { it.component == component } ?: return dismiss()
    val manager = env.vm.container.components
    val installed = s.installed
    val text = buildString {
        append(component.usage).append("。")
        when {
            s.busy -> append("正在下载，").append(componentValue(s)).append("。")
            installed == null -> append("Python、BT、JS 引擎和播放内核都不在安装包里，第一次用到时自动下载，也可以现在下载。")
            else -> {
                append("已安装 ").append(installed.version.ifBlank { installed.compat }).append("（r").append(installed.revision).append("，")
                append(installed.abi).append("，").append(SettingsItems.formatSize(installed.size)).append("）。")
                if (s.updateAvailable) append("有新版 r").append(s.latest?.revision).append("。")
            }
        }
        (s.task as? ComponentTask.Failed)?.let { append("\n上次失败：").append(it.message) }
        if (s.loaded && installed != null) append("\n正在使用中：删除要先重启应用，更新在下次启动后生效。")
    }
    GlassAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(component.title) },
        text = { Text(text) },
        confirmButton = {
            when {
                s.busy -> TextButton(onClick = { manager.cancel(component); dismiss() }) { Text("取消下载") }
                installed == null -> TextButton(onClick = { manager.install(component); dismiss() }) { Text(if (s.task is ComponentTask.Failed) "重试" else "下载") }
                s.updateAvailable -> TextButton(onClick = { manager.install(component); dismiss() }) { Text("更新") }
                else -> TextButton(onClick = dismiss) { Text("关闭") }
            }
        },
        dismissButton = {
            if (installed != null && !s.busy && !s.loaded) {
                TextButton(onClick = { env.vm.deleteComponent(component); dismiss() }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            } else if (s.busy || installed == null || s.updateAvailable) {
                TextButton(onClick = dismiss) { Text("关闭") }
            }
        },
    )
}

/**
 * 全局下载进度（任何页面都能看到）：打开 .py 站点、播放磁力时组件在后台下载，页面本身只显示「加载中」。
 * 失败提示 8 秒后自动消失（电视上没法点关闭）；取消在设置里。
 */
@Composable
fun ComponentDownloadBanner(manager: ComponentManager, modifier: Modifier = Modifier) {
    val activity by manager.activity.collectAsStateWithLifecycle()
    val entry = activity.entries.firstOrNull { it.value !is ComponentTask.Failed } ?: activity.entries.firstOrNull()
    entry?.let { (c, t) ->
        if (t is ComponentTask.Failed) {
            LaunchedEffect(c, t) {
                delay(8_000)
                manager.dismiss(c)
            }
        }
    }
    AnimatedVisibility(visible = entry != null, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        val (c, t) = entry ?: return@AnimatedVisibility
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            modifier = Modifier.statusBarsPadding().padding(12.dp).widthIn(max = 420.dp).fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val title = when (t) {
                        is ComponentTask.Downloading -> "正在下载 ${c.title}"
                        ComponentTask.Verifying -> "正在校验 ${c.title}"
                        is ComponentTask.Failed -> "${c.title} 下载失败"
                    }
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (t is ComponentTask.Downloading && t.total > 0) {
                        Text(
                            "${SettingsItems.formatSize(t.read)} / ${SettingsItems.formatSize(t.total)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                when (t) {
                    is ComponentTask.Downloading ->
                        if (t.total > 0) {
                            LinearProgressIndicator(progress = { (t.read.toFloat() / t.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    ComponentTask.Verifying -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is ComponentTask.Failed -> Text(
                        t.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (t !is ComponentTask.Failed) {
                    Text(
                        "${c.usage}。只下载一次，之后不用再等",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
