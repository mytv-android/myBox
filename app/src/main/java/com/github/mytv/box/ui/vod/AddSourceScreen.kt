package com.github.mytv.box.ui.vod

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigPreview
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAction
import com.github.mytv.box.ui.components.GlassActionRow
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.StatXl
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.home.PushDialog
import com.github.mytv.box.ui.home.relativeDay
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.theme.glassPrimary
import com.github.mytv.box.tvbox.LocalFiles
import com.github.mytv.box.vod.ConfigUrls
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 添加仓库（设计稿 S02「输入配置地址」）：边输入边识别、停止输入 800 ms 后预检；最近用过的地址一点即回填；
 * 也可以从本机文件导入（SAF 长期授权；有相对引用时补选所在文件夹，直接用 content:// 加载），
 * 或者直接手填文件路径（`/storage/emulated/0/TV/config.json`）：读不了时在预检下面给出「所有文件访问」的授权入口。
 * v0.7：品牌色网格氛围底、大标题；地址和名称是玻璃输入框，预检结果是一块玻璃面板（大号数字写站点、直播、解析、线路），
 * 「添加并加载」固定在底部。[onScan] 非空时（手机）右上角多一个「扫码」：扫到后回到这一页并填好地址。
 */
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
    // 从系统设置的「所有文件访问」回来、本机路径变得读得了：重新预检一次
    var accessTick by remember { mutableIntStateOf(0) }
    // 预检：停止输入 800 ms 后下载并试解析
    LaunchedEffect(url, accessTick) {
        preview = null
        val u = url.trim()
        if (u.length < 6) { checking = false; return@LaunchedEffect }
        delay(800)
        checking = true
        preview = container.sources.preview(u)
        checking = false
    }
    var pendingLocal by remember { mutableStateOf<LocalConfigImport?>(null) }
    var localMessage by remember { mutableStateOf<String?>(null) }
    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val selected = pendingLocal
        pendingLocal = null
        if (tree == null || selected == null) {
            localMessage = "没有授权所在文件夹，配置里的相对 jar 等文件仍无法读取"
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val local = completeLocalConfigImport(context, selected, tree)
            if (local != null) {
                url = local.url
                if (name.isBlank()) name = local.name
                localMessage = null
            } else {
                localMessage = "刚才选的配置不在这个文件夹里，请重新选择它所在的文件夹"
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val local = importLocalConfig(context, uri)
            if (local == null) {
                localMessage = "读不了这个文件，请重新选择"
                return@launch
            }
            url = local.url
            if (name.isBlank()) name = local.name
            if (local.needsDirectory) {
                pendingLocal = local
                localMessage = "配置还引用同目录的 jar 等文件，请再授权它所在的文件夹"
                runCatching { treePicker.launch(Uri.parse(local.url)) }
                    .onFailure { localMessage = "系统文件夹选择器不可用，请换用支持 SAF 的设备或文件管理器" }
            } else {
                localMessage = null
            }
        }
    }
    // Android TV 的系统没有文件选择器（点了只会弹系统的英文提示）：说明原因，改用手填路径
    val pickerAvailable = remember { LocalFileAccess.hasDocumentPicker(context) }
    val pickFile = {
        if (pickerAvailable) {
            picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*"))
        } else {
            localMessage = "这台设备没有系统文件选择器：请在地址栏直接输入文件路径，读不了时按提示打开「所有文件访问」"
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
    val submitButton: @Composable (Modifier) -> Unit = { m ->
        Button(
            onClick = ::submit, enabled = url.isNotBlank(),
            modifier = m.fillMaxWidth().height(if (tv) 52.dp else 56.dp).tvFocus(RoundedCornerShape(50)),
        ) {
            Icon(Icons.Rounded.Download, null)
            Spacer(Modifier.width(8.dp))
            Text(if (exists) "重新加载" else "添加并加载", style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
        }
    }

    AmbientScaffold(
        title = "添加仓库",
        back = back,
        actions = {
            if (onScan != null && !tv) {
                PageAction(Icons.Rounded.QrCodeScanner, "扫码", onClick = onScan)
                Spacer(Modifier.width(8.dp))
            }
        },
        // 设计稿 S02：「添加并加载」固定在底部，键盘弹出时跟着上移；内容从按钮下面滚过，按钮后面压一层渐暗
        bottomBar = {
            if (!tv) {
                val fade = MaterialTheme.colorScheme.surface
                Box(
                    Modifier.fillMaxWidth()
                        .background(Brush.verticalGradient(0f to fade.copy(alpha = 0f), .45f to fade.copy(alpha = .85f), 1f to fade.copy(alpha = .92f)))
                        .navigationBarsPadding().imePadding().padding(start = Space.Page, end = Space.Page, top = 20.dp, bottom = 16.dp),
                ) {
                    submitButton(Modifier)
                }
            }
        },
    ) { padding ->
        // 顶部、底部留白放进滚动内容里：内容能滚到折叠的标题栏和底部按钮下面
        Column(
            Modifier.fillMaxSize().then(if (tv) Modifier.padding(padding).imePadding() else Modifier).verticalScroll(rememberScrollState())
                .then(if (tv) Modifier else Modifier.padding(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding()))
                .padding(horizontal = if (tv) 48.dp else 16.dp, vertical = 8.dp),
        ) {
            Column(Modifier.widthIn(max = 640.dp)) {
                if (tv) {
                    RemoteKeyboard(value = url, onValueChange = { url = it }, onSubmit = ::submit, submitLabel = "添加")
                } else {
                    TextField(
                        value = url, onValueChange = { url = it },
                        label = { Text("配置地址") },
                        placeholder = { Text("https://example.com/tv.json") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        trailingIcon = {
                            if (url.isNotEmpty()) IconButton(onClick = { url = "" }) { Icon(Icons.Rounded.Close, "清空") }
                            else IconButton(onClick = {
                                clipboard.getText()?.text?.let { t -> url = ConfigUrls.extract(t) ?: t.trim() }
                            }) { Icon(Icons.Rounded.ContentPaste, "粘贴") }
                        },
                        shape = GlassFieldShape, colors = glassFieldColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    )
                }
                // 识别到的地址特征（设计稿 `.a7-note`：主色小图标 + 13 sp 说明）
                ConfigUrls.hints(url).forEach { h ->
                    Row(Modifier.padding(top = 8.dp, start = 18.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (h == ConfigUrls.Hint.Key) Icons.Rounded.Key else Icons.Rounded.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(6.dp))
                        Text(h.text, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val c = clip
                if (c != null && !tv) {
                    ClipSuggestion(c, Modifier.padding(top = 12.dp)) { url = c; clip = null }
                }
                if (!tv) {
                    Spacer(Modifier.height(12.dp))
                    TextField(
                        value = name, onValueChange = { name = it }, label = { Text("名称") },
                        placeholder = { Text(if (url.isBlank()) "可留空" else SourceRepository.defaultName(url.trim())) },
                        trailingIcon = if (name.isBlank()) ({ Text("留空用域名", style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 16.dp)) }) else null,
                        singleLine = true,
                        shape = GlassFieldShape, colors = glassFieldColors(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    )
                }
                Spacer(Modifier.height(if (preview != null || checking) 16.dp else 0.dp))
                PreviewPanel(preview, checking)
                // 手填的本机路径：现在读不读得了、缺不缺「所有文件访问」，授权回来后自动重新预检
                if (LocalFiles.pathOf(url) != null) {
                    Spacer(Modifier.height(10.dp))
                    LocalPathStatus(url, onReadable = { accessTick++ }, refreshWhenMissing = true)
                }
                Spacer(Modifier.height(16.dp))
                // 不是网址的来源：本机文件、从电脑推送（设计稿 `.gbtn-row`）
                GlassActionRow {
                    GlassAction(Icons.Rounded.FolderOpen, "本机文件", onClick = pickFile)
                    GlassAction(Icons.Rounded.AltRoute, "从电脑推送", onClick = { push = true })
                }
                localMessage?.let { message ->
                    Text(
                        message,
                        style = NoteStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                    )
                }
                if (tv) {
                    Spacer(Modifier.height(20.dp))
                    submitButton(Modifier)
                }
                if (recent.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 24.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "最近用过", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { scope.launch { container.vodPrefs.clearConfigHistory() } }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("清空") }
                    }
                    GlassPanel {
                        recent.forEachIndexed { i, r ->
                            if (i > 0) PanelDivider()
                            Row(
                                Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(20.dp), 1.02f)
                                    .clickable { url = r.url; if (name.isBlank()) name = r.name }
                                    .heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(18.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(ConfigUrls.short(r.url), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(listOfNotNull(r.name.takeIf(String::isNotBlank), r.time.takeIf { it > 0 }?.let(::relativeDay)).joinToString("，"), style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { scope.launch { container.vodPrefs.forgetConfig(r.url) } }) { Icon(Icons.Rounded.Close, "删除这条", Modifier.size(20.dp)) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (push) PushDialog { push = false }
}

private val NoteStyle @Composable get() = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp)

/** 剪贴板里有配置地址：一行主色玻璃提示，点一下填进去。 */
@Composable
private fun ClipSuggestion(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    CompositionLocalProvider(LocalContentColor provides c.onPrimaryContainer) {
        Row(
            modifier.fillMaxWidth().glassPrimary(shape).clickable(onClick = onClick).padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.ContentPaste, null, Modifier.size(20.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("剪贴板里有一个地址", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.SemiBold)
                Text(ConfigUrls.masked(text), style = NoteStyle, color = c.onPrimaryContainer.copy(alpha = .75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            Text("粘贴", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.SemiBold, color = c.primary)
        }
    }
}

/**
 * 预检结果（设计稿 S02 pin5 `.a7-panel.glass`）：状态点 + 「预检通过」+ 用时；通过时大号数字写站点、直播源、解析和线路，
 * 下面是多仓、爬虫包、读取方式；没通过时写原因，并说明仍然可以添加。
 */
@Composable
private fun PreviewPanel(p: ConfigPreview?, checking: Boolean) {
    if (p == null && !checking) return
    val c = MaterialTheme.colorScheme
    val ok = p != null && p.error == null
    Column(
        Modifier.fillMaxWidth().glass(PanelShape).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when {
                checking -> LoadingIndicator(Modifier.size(24.dp))
                ok -> Box(Modifier.size(10.dp).background(c.primary, CircleShape))
                else -> Icon(Icons.Rounded.ErrorOutline, null, Modifier.size(22.dp), tint = c.error)
            }
            Spacer(Modifier.width(10.dp))
            Text(
                when {
                    checking -> "正在预检…"
                    ok -> "预检通过"
                    p?.needsKey == true -> "需要密钥"
                    else -> "预检没通过"
                },
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), fontWeight = FontWeight.SemiBold,
                color = if (p != null && !ok) c.error else c.onSurface, modifier = Modifier.weight(1f),
            )
            if (p != null) Text(latencyText(p.elapsedMs, false), style = NoteStyle, color = c.onSurfaceVariant)
        }
        if (p != null && !checking) {
            if (!ok) {
                Text(p.error.orEmpty(), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp))
                Text("预检没通过也能添加，加载页会给出具体原因。", style = NoteStyle, color = c.onSurfaceVariant)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    // 多仓索引本身没有站点：只写线路数
                    if (p.siteCount > 0 || p.lines.isEmpty()) {
                        StatXl(p.siteCount.toString(), "站点")
                        StatXl(p.liveCount.toString(), "直播源")
                        StatXl(p.parseCount.toString(), "解析")
                    }
                    if (p.lines.isNotEmpty()) StatXl(p.lines.size.toString(), "线路")
                }
                val notes = buildList<Triple<ImageVector, String, String?>> {
                    if (p.lines.isNotEmpty()) add(Triple(Icons.Rounded.AltRoute, "多仓订阅，默认 ${p.lines.first().name}", null))
                    p.spider?.let { add(Triple(Icons.Rounded.Extension, "需要爬虫包 " + it.substringBefore(";").substringAfterLast('/'), null)) }
                    if (p.decodeKind.isNotBlank()) add(Triple(Icons.Rounded.Key, "读取方式", p.decodeKind))
                }
                if (notes.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        notes.forEach { (icon, text, trailing) -> PreviewLine(icon, text, trailing) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewLine(icon: ImageVector, text: String, trailing: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(text, style = NoteStyle, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (trailing != null) Text(trailing, style = NoteStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}
