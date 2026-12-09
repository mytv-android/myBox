package com.mytv.box.ui.vod

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigPreview
import com.mytv.box.data.SourceRepository
import com.mytv.box.ui.home.PushDialog
import com.mytv.box.ui.home.relativeDay
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.vod.ConfigUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 添加仓库（设计稿 S02）：边输入边识别、停止输入 800 ms 后预检；最近用过的地址一点即回填；
 * 也可以从本机文件导入（SAF，复制进应用私有目录后用 file:// 加载）。
 * [onScan] 非空时（手机）地址栏右侧多一个「扫码」：扫配置二维码，扫到后回到这一页并填好地址。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSourceScreen(container: AppContainer, initialUrl: String?, back: () -> Unit, onScan: (() -> Unit)? = null) {
    val tv = LocalIsTv.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf(initialUrl.orEmpty()) }
    var name by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<ConfigPreview?>(null) }
    var checking by remember { mutableStateOf(false) }
    var clip by remember { mutableStateOf<String?>(null) }
    var push by remember { mutableStateOf(false) }
    val recent by container.vodPrefs.apiHistory.collectAsState(emptyList())
    val subs by container.sources.subscriptions.collectAsState(emptyList())
    val clipboard = LocalClipboardManager.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    // 回到前台时看一眼剪贴板：里面是配置地址就提示一键粘贴
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(300)
            val text = runCatching { clipboard.getText()?.text }.getOrNull()
            val found = text?.let(ConfigUrls::extract)
            clip = found?.takeIf { it != url.trim() && ConfigUrls.looksLikeConfig(it) }
        }
    }
    // 预检：停止输入 800 ms 后下载并试解析
    LaunchedEffect(url) {
        preview = null
        val u = url.trim()
        if (u.length < 6) { checking = false; return@LaunchedEffect }
        delay(800)
        checking = true
        preview = container.sources.preview(u)
        checking = false
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val local = importLocalConfig(context, uri)
            if (local != null) {
                url = local.first
                if (name.isBlank()) name = local.second
            }
        }
    }
    val exists = subs.any { it.url == url.trim() }
    fun submit() {
        val u = url.trim()
        if (u.isEmpty()) return
        scope.launch {
            container.sources.addSubscription(name, u)
            back()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("添加仓库") },
                navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                actions = {
                    IconButton(onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) }) {
                        Icon(Icons.Rounded.FolderOpen, "从文件导入")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = if (tv) 48.dp else 16.dp, vertical = 8.dp),
        ) {
            Column(Modifier.widthIn(max = 640.dp)) {
                if (tv) {
                    RemoteKeyboard(value = url, onValueChange = { url = it }, onSubmit = ::submit, submitLabel = "添加")
                } else {
                    OutlinedTextField(
                        value = url, onValueChange = { url = it },
                        label = { Text("配置地址") },
                        placeholder = { Text("https://example.com/tv.json") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = {
                            if (url.isNotEmpty()) IconButton(onClick = { url = "" }) { Icon(Icons.Rounded.Close, "清空") }
                            else Row {
                                IconButton(onClick = {
                                    clipboard.getText()?.text?.let { t -> url = ConfigUrls.extract(t) ?: t.trim() }
                                }) { Icon(Icons.Rounded.ContentPaste, "粘贴") }
                                if (onScan != null) IconButton(onClick = onScan) { Icon(Icons.Rounded.QrCodeScanner, "扫码") }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                ConfigUrls.hints(url).forEach { h ->
                    Row(Modifier.padding(top = 6.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (h == ConfigUrls.Hint.Key) Icons.Rounded.Key else Icons.Rounded.Info, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(h.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                val c = clip
                if (c != null && !tv) {
                    Surface(
                        onClick = { url = c; clip = null }, color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ContentPaste, null)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("剪贴板里有一个地址", style = MaterialTheme.typography.labelLarge)
                                Text(ConfigUrls.masked(c), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text("粘贴", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (!tv) {
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, label = { Text("名称") },
                        placeholder = { Text(if (url.isBlank()) "可留空" else SourceRepository.defaultName(url.trim())) },
                        supportingText = { Text("留空时用地址里的域名") },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(12.dp))
                PreviewCard(preview, checking)
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = ::submit, enabled = url.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().height(52.dp).tvFocus(RoundedCornerShape(50)),
                ) {
                    Icon(Icons.Rounded.Download, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (exists) "重新加载" else "添加并加载")
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.FolderOpen, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("本机文件")
                    }
                    OutlinedButton(onClick = { push = true }, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.AltRoute, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("从电脑推送")
                    }
                }
                Text(
                    "预检失败时也能添加，加载页会给出具体原因。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 10.dp, bottom = 24.dp),
                )
                if (recent.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("最近用过", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { container.vodPrefs.clearConfigHistory() } }) { Text("清空") }
                    }
                    recent.forEach { r ->
                        Surface(
                            onClick = { url = r.url; if (name.isBlank()) name = r.name },
                            shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).tvFocus(RoundedCornerShape(12.dp), 1.02f),
                        ) {
                            Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(ConfigUrls.short(r.url), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(r.name.takeIf(String::isNotBlank), r.time.takeIf { it > 0 }?.let(::relativeDay)).joinToString("，"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { scope.launch { container.vodPrefs.forgetConfig(r.url) } }) { Icon(Icons.Rounded.Close, "删除这条") }
                            }
                        }
                    }
                }
            }
        }
    }
    if (push) PushDialog { push = false }
}

/** 预检结果（设计稿 S02 pin5）。 */
@Composable
private fun PreviewCard(p: ConfigPreview?, checking: Boolean) {
    if (p == null && !checking) return
    val c = MaterialTheme.colorScheme
    val ok = p != null && p.error == null
    Card(
        colors = CardDefaults.cardColors(containerColor = if (p != null && !ok) c.errorContainer.copy(alpha = .6f) else c.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                when {
                    checking -> LoadingIndicator(Modifier.size(24.dp))
                    ok -> Icon(Icons.Rounded.CheckCircle, null, tint = c.primary)
                    else -> Icon(Icons.Rounded.ErrorOutline, null, tint = c.error)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    when {
                        checking -> "正在预检…"
                        ok -> "预检通过"
                        p?.needsKey == true -> "需要密钥"
                        else -> "预检没通过"
                    },
                    style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
                )
                if (p != null) Text(latencyText(p.elapsedMs, false), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            }
            if (p != null && !checking) {
                if (!ok) {
                    Text(p.error.orEmpty(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                } else {
                    if (p.lines.isNotEmpty()) PreviewLine(Icons.Rounded.AltRoute, "多仓订阅，${p.lines.size} 条线路", "默认 ${p.lines.first().name}")
                    if (p.siteCount > 0 || p.lines.isEmpty()) PreviewLine(Icons.Rounded.Apps, "${p.siteCount} 个站点，${p.liveCount} 个直播源，${p.parseCount} 个解析", null)
                    p.spider?.let { PreviewLine(Icons.Rounded.Extension, "需要爬虫包", it.substringBefore(";").substringAfterLast('/')) }
                    if (p.decodeKind.isNotBlank()) PreviewLine(Icons.Rounded.Key, "读取方式", p.decodeKind)
                }
            }
        }
    }
}

@Composable
private fun PreviewLine(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, trailing: String?) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 把用户选的文件复制进 `files/local_configs/`，返回 file:// 地址与文件名。 */
suspend fun importLocalConfig(context: Context, uri: Uri): Pair<String, String>? = withContext(Dispatchers.IO) {
    runCatching {
        val display = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "config.json"
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
        val dir = File(context.filesDir, "local_configs").apply { mkdirs() }
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).take(4).joinToString("") { "%02x".format(it) }
        val safe = display.replace(Regex("[^\\w.\\-\\u4e00-\\u9fa5]"), "_")
        val file = File(dir, "${hash}_$safe")
        file.writeBytes(bytes)
        "file://" + file.absolutePath to display.substringBeforeLast('.')
    }.getOrNull()
}
