package com.github.mytv.box.ui.share

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.AppContainer
import com.github.mytv.box.share.ImportKind
import com.github.mytv.box.share.ImportLinks
import com.github.mytv.box.share.ImportSource
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 收到 `mybox://import...` 时先弹这一页：显示来源类型、名称、脱敏后的地址、账号概况和必要提示，
 * 用户点「确认导入」后才调用 [ImportRunner] 真正写入。手机是底部面板，电视是对话框。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(
    container: AppContainer,
    source: ImportSource,
    onDismiss: () -> Unit,
    onImported: (ImportOutcome) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(source) { mutableStateOf(false) }
    var error by remember(source) { mutableStateOf<String?>(null) }

    fun confirm() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                val outcome = ImportRunner.run(container, source)
                busy = false
                Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                onImported(outcome)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                busy = false
                error = e.message ?: "导入失败"
            }
        }
    }

    val content: @Composable () -> Unit = { ImportContent(source, busy, error) }
    if (LocalIsTv.current) {
        GlassAlertDialog(
            onDismissRequest = { if (!busy) onDismiss() },
            confirmButton = {
                TextButton(
                    onClick = ::confirm, enabled = !busy,
                    modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                ) { Text(if (busy) "正在导入…" else "确认导入") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") }
            },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { content() } },
        )
    } else {
        GlassBottomSheet(
            onDismissRequest = { if (!busy) onDismiss() },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.navigationBarsPadding().verticalScroll(rememberScrollState())) {
                content()
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                    Button(onClick = ::confirm, enabled = !busy, shape = RoundedCornerShape(50)) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (busy) "正在导入…" else "确认导入")
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportContent(source: ImportSource, busy: Boolean, error: String?) {
    val kind = source.kind
    val title = source.name ?: ImportLinks.defaultName(source)
    val address = ImportLinks.displayAddress(source)
    val account = ImportLinks.accountSummary(source)
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(kindIcon(kind), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = 12.dp)) {
                Text("导入${kind.label}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("mybox://import 链接", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(horizontal = 8.dp)) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    InfoRow("名称", title)
                    InfoRow("类型", kind.label)
                    InfoRow("地址", address, monospace = true)
                    account?.let { InfoRow("账号", it) }
                }
            }
        }
        if (busy) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text("正在导入，请稍候…", style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            }
        }
        error?.let { message ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                Text(
                    message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ImportLinks.warnings(source).forEach { warning ->
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Text(
                        warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String, monospace: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(44.dp).padding(top = 1.dp),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = if (monospace) FontFamily.Monospace else null,
                fontSize = if (monospace) 13.sp else 14.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = if (monospace) 4 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun kindIcon(kind: ImportKind): ImageVector = when (kind) {
    ImportKind.Vod -> Icons.Rounded.AddLink
    ImportKind.Live -> Icons.Rounded.LiveTv
    ImportKind.Conflux -> Icons.Rounded.Extension
    ImportKind.ConfluxSubscription -> Icons.Rounded.RssFeed
    ImportKind.Emby -> Icons.Rounded.Dns
    ImportKind.WebDav -> Icons.Rounded.Cloud
    ImportKind.AList -> Icons.Rounded.FolderOpen
    ImportKind.Smb -> Icons.Rounded.FolderOpen
    ImportKind.Netdisk -> Icons.Rounded.CloudSync
}
