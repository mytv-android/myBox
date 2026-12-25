package com.github.mytv.box.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import com.github.mytv.box.data.ConfigPreview
import com.github.mytv.box.tvbox.Depot
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.components.GlassAction
import com.github.mytv.box.ui.components.GlassActionRow
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.remote.Incoming
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.FilmTitleXlStyle
import com.github.mytv.box.ui.theme.LargeTitleStyle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.PageSubtitleStyle
import com.github.mytv.box.ui.theme.PanelShape
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.BrandMark
import com.github.mytv.box.ui.vod.DiagnosticsCard
import com.github.mytv.box.ui.vod.LocalPathStatus
import com.github.mytv.box.ui.vod.QrCode
import com.github.mytv.box.ui.vod.RemoteKeyboard
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.LoadFailure
import com.github.mytv.box.vod.LoadProgress
import com.github.mytv.box.vod.LoadStep
import com.github.mytv.box.vod.RecentConfig
import com.github.mytv.box.vod.db.ConfigMeta
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** 品牌渐变背景（设计稿 S01：下载前用品牌渐变；电视只做渐变压暗，不依赖模糊）。 */
@Composable
private fun Modifier.brandBackground(): Modifier {
    val c = MaterialTheme.colorScheme
    return background(Brush.verticalGradient(listOf(c.primaryContainer.copy(alpha = .55f), c.surface, c.surface)))
}

// ------------------------------------------------------------------------------------- S01 加载

/** 冷启动闪屏：读缓存配置的那一瞬显示品牌标记。 */
@Composable
fun SplashScreen() {
    Box(Modifier.fillMaxSize().brandBackground(), contentAlignment = Alignment.Center) { BrandMark() }
}

/**
 * 设计稿 S01：把每一步摊开给用户看。品牌标记下是当前仓库与线路；加载超过 1 秒才出现形变指示器。
 * 任何时候都能先进入观看历史；电视上菜单键直接换仓库。
 */
@Composable
fun ConfigLoadingScreen(progress: LoadProgress?, fallbackTitle: String, onHistory: () -> Unit, onSwitch: () -> Unit) {
    val tv = LocalIsTv.current
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(1000); slow = true }
    val steps = progress?.steps.orEmpty()
    val running = steps.firstOrNull { it.status == LoadStep.Status.RUNNING }
    Box(
        Modifier.fillMaxSize().then(if (tv) Modifier.brandBackground() else Modifier).onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
            when (e.key) {
                Key.Menu -> { onSwitch(); true }
                // 设计稿 S01 电视按键：返回键先看观看历史，不必干等站点准备好
                Key.Back, Key.Escape -> { onHistory(); true }
                else -> false
            }
        },
    ) {
        // 设计稿 S01 v0.7：下载前铺品牌色网格；电视保持品牌渐变
        if (!tv) AmbientBackdrop(null, Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = if (tv) 48.dp else Space.Page, vertical = if (tv) 27.dp else 16.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            AnimatedVisibility(progress?.note != null, enter = fadeIn(), modifier = if (tv) Modifier else Modifier.align(Alignment.CenterHorizontally)) {
                // 线路回退提示：电视是 tertiary 实心胶囊，手机是玻璃胶囊（设计稿 S01「线路一超时，已改用线路二」）
                Row(
                    Modifier.padding(bottom = 16.dp)
                        .then(if (tv) Modifier.background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(50)) else Modifier.glass(RoundedCornerShape(50)))
                        .padding(start = 14.dp, end = 18.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.AltRoute, null, Modifier.size(18.dp), tint = if (tv) LocalContentColor.current else MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(8.dp))
                    Text(progress?.note.orEmpty(), style = MaterialTheme.typography.bodyMedium, fontWeight = if (tv) null else FontWeight.Medium)
                }
            }
            Spacer(Modifier.height(if (tv) 24.dp else 72.dp))
            if (tv) BrandMark(subtitle = progress?.title ?: fallbackTitle, size = 96) else BrandWordmark(progress?.title ?: fallbackTitle)
            Spacer(Modifier.height(if (tv) 28.dp else 40.dp))
            Column(Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(48.dp)) {
                    if (slow) LoadingIndicator(Modifier.size(40.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        running?.let { "正在${it.label}" + (it.detail.takeIf(String::isNotEmpty)?.let { d -> " $d" } ?: "") } ?: "正在准备",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (running?.label == "下载配置" && slow) {
                    LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                }
                Spacer(Modifier.height(if (tv) 8.dp else 14.dp))
                // 步骤清单：电视是实心卡片，手机是玻璃面板（设计稿 S01 `.a7-panel.glass`）
                Column(
                    Modifier.fillMaxWidth().then(
                        if (tv) Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(12.dp)) else Modifier.glass(PanelShape),
                    ).padding(vertical = if (tv) 8.dp else 12.dp, horizontal = if (tv) 0.dp else 4.dp),
                ) {
                    steps.forEach { StepRow(it) }
                    if (steps.isEmpty()) StepRow(LoadStep("下载配置", LoadStep.Status.RUNNING))
                }
                Spacer(Modifier.height(if (tv) 24.dp else 32.dp))
                if (tv) {
                    KeyHint("返回", "先看观看历史")
                    KeyHint("菜单", "换仓库或线路")
                } else {
                    FilledTonalButton(onClick = onHistory, modifier = Modifier.align(Alignment.CenterHorizontally).height(48.dp), contentPadding = PaddingValues(horizontal = 22.dp)) {
                        Icon(Icons.Rounded.History, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("先看观看历史")
                    }
                    Text(
                        "站点准备好后会自动进入首页",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StepRow(step: LoadStep) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        when (step.status) {
            LoadStep.Status.DONE -> Icon(Icons.Rounded.CheckCircle, null, tint = c.primary, modifier = Modifier.size(20.dp))
            LoadStep.Status.FAILED -> Icon(Icons.Rounded.Error, null, tint = c.error, modifier = Modifier.size(20.dp))
            LoadStep.Status.RUNNING -> LoadingIndicator(Modifier.size(20.dp))
            LoadStep.Status.WAITING -> Icon(Icons.Rounded.RadioButtonUnchecked, null, tint = c.outline, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            step.label, style = MaterialTheme.typography.bodyMedium,
            color = if (step.status == LoadStep.Status.WAITING) c.onSurfaceVariant else c.onSurface,
            fontWeight = if (step.status == LoadStep.Status.RUNNING) FontWeight.SemiBold else FontWeight.Normal,
        )
        Spacer(Modifier.width(12.dp))
        Text(step.detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
fun KeyHint(key: String, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(6.dp)) {
            Text(key, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val DECODE_KINDS = listOf("明文 JSON", "Base64（** 标记）", "2423 密文", ";pk; 密钥")

/** 解析器错误消息里的列号（「第 37 行第 5 列」）；没给列号时只显示行。 */
private val COLUMN = Regex("第\\s*(\\d+)\\s*列")

/**
 * 设计稿 S01 错误页：出错的行列号与原文，旁边就是恢复办法。
 * 首选「用上次成功的配置继续」，其次重试、查看原文、换仓库。
 */
@Composable
fun ConfigErrorScreen(
    failure: LoadFailure?,
    url: String,
    fallbackMessage: String,
    meta: ConfigMeta?,
    hasCache: Boolean,
    onUseCache: () -> Unit,
    onRetry: () -> Unit,
    onSwitch: () -> Unit,
    onEditKey: () -> Unit,
    /** 输入 ;pk; 密钥后写回地址（设计稿 S20 加密配置对话框）；为 null 时退回改地址页。 */
    onKey: ((String) -> Unit)? = null,
    /** 多仓订阅里当前线路之外的备用线路（设计稿 S20「换到线路二」）。 */
    nextLine: Depot? = null,
    onNextLine: (() -> Unit)? = null,
    onEditUrl: (() -> Unit)? = null,
    online: Boolean = true,
    retries: Int = 0,
) {
    val tv = LocalIsTv.current
    var showRaw by rememberSaveable { mutableStateOf(false) }
    var keyDialog by remember { mutableStateOf(false) }
    val parseError = failure?.line != null
    // 设计稿 S01：错误定位写清行列号。行号由解析器给出；列号优先用解析层估算的值，其次从消息里读
    val errorColumn = failure?.column ?: failure?.message?.let { COLUMN.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
    val title = when {
        failure?.needsKey == true -> "配置是加密的"
        parseError -> "配置无法解析"
        failure?.httpCode != null -> "配置下载失败"
        else -> "配置加载失败"
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        if (!tv) AmbientBackdrop(null, Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = if (tv) 48.dp else Space.Page, vertical = if (tv) 27.dp else 16.dp),
        ) {
            Column(Modifier.widthIn(max = 720.dp)) {
                if (!tv) Spacer(Modifier.height(36.dp))
                ShapedIcon(Icons.Rounded.DataObject, MaterialShapes.Cookie9Sided, MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                Spacer(Modifier.height(16.dp))
                Text(title, style = if (tv) MaterialTheme.typography.headlineSmall else LargeTitleStyle)
                Spacer(Modifier.height(8.dp))
                Text(
                    "「${failure?.title ?: url}」" + (failure?.message ?: fallbackMessage) +
                        // 设计稿 S01：列号是估算值时明确写「附近」，避免被当成精确位置
                        (errorColumn?.takeIf { failure?.message?.contains("列") != true }?.let { "（第 $it 列附近）" } ?: "") +
                        // 设计稿 S20：能判断不是用户网络问题时直接说清楚，少一次瞎折腾
                        if (failure?.httpCode != null && online) "。这不是你的网络问题，其它网站都能打开。" else "",
                    style = if (tv) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // 手填的本机路径缺「所有文件访问」/ 存储权限：授权入口直接摆在出错原因下面，授权回来后自动重试；
                // 电视上焦点直接落在授权按钮上，遥控器按一下确定就去授权
                if (failure?.localDenied == true) {
                    Spacer(Modifier.height(14.dp))
                    LocalPathStatus(
                        url, Modifier.widthIn(max = 460.dp), prominent = true, afterGrant = "自动重试",
                        onReadable = onRetry, refreshWhenMissing = true, autoFocus = tv,
                    )
                }
                val text = failure?.text
                if (text != null && failure.line != null) {
                    Spacer(Modifier.height(16.dp))
                    Snippet(text, failure.line)
                }
                if (failure?.decodeKind != null || parseError) {
                    Spacer(Modifier.height(14.dp))
                    Text("已尝试的读取方式", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DECODE_KINDS.forEach { k ->
                            val tried = failure?.decodeKind?.let { d -> k.startsWith(d.take(2)) || d.contains(k.take(4)) } == true
                            Surface(
                                color = if (tried) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (tried) Icons.Rounded.Close else Icons.Rounded.Remove, null, Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(k, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (tv) {
                    InfoRow(Icons.Rounded.Link, "配置地址", url)
                    if (meta != null && meta.lastSuccess > 0) {
                        InfoRow(Icons.Rounded.Schedule, "上次成功", "${relativeTime(meta.lastSuccess)}，${meta.siteCount} 个站点")
                    }
                } else {
                    // 设计稿 S01 v0.7：地址与上次成功放在一块玻璃面板上
                    GlassPanel {
                        PanelInfo(Icons.Rounded.Link, "配置地址", url)
                        if (meta != null && meta.lastSuccess > 0) {
                            PanelDivider()
                            PanelInfo(Icons.Rounded.Schedule, "上次成功", "${relativeTime(meta.lastSuccess)}，${meta.siteCount} 个站点")
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                if (failure?.needsKey == true) {
                    Button(
                        onClick = { if (onKey != null) keyDialog = true else onEditKey() },
                        modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Rounded.Key, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("补上 ;pk; 密钥")
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (nextLine != null && onNextLine != null) {
                    FilledTonalButton(onClick = onNextLine, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.AltRoute, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("换到${nextLine.name}")
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (hasCache) {
                    Button(onClick = onUseCache, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Restore, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (meta != null && meta.lastSuccess > 0) "用${relativeDay(meta.lastSuccess)}的配置继续" else "用上次的配置继续")
                    }
                    Spacer(Modifier.height(8.dp))
                }
                if (!tv) {
                    // 设计稿 S01 v0.7：次要恢复办法是一排玻璃按钮
                    GlassActionRow {
                        GlassAction(Icons.Rounded.Refresh, "重试", onRetry)
                        if (failure?.text != null) GlassAction(Icons.Rounded.Description, "查看原文", { showRaw = true })
                        GlassAction(Icons.Rounded.SwapHoriz, "换仓库", onSwitch)
                        if (onEditUrl != null) GlassAction(Icons.Rounded.Edit, "改地址", onEditUrl)
                    }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(onClick = onRetry, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("重试")
                    }
                    if (failure?.text != null) {
                        OutlinedButton(onClick = { showRaw = true }, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                            Icon(Icons.Rounded.Description, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("查看原文")
                        }
                    }
                    OutlinedButton(onClick = onSwitch, modifier = Modifier.weight(1f).tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.SwapHoriz, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("换仓库")
                    }
                }
                if (onEditUrl != null && tv) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onEditUrl, modifier = Modifier.fillMaxWidth().tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("修改配置地址")
                    }
                }
                Spacer(Modifier.height(20.dp))
                DiagnosticsCard(
                    listOfNotNull(
                        "地址 $url",
                        failure?.httpCode?.let { "HTTP $it" },
                        failure?.elapsedMs?.takeIf { it > 0 }?.let { "用时 ${"%.1f".format(it / 1000f)} 秒" },
                        "已重试 $retries 次",
                        if (online) "网络 已连接" else "网络 没连上",
                        failure?.decodeKind?.let { "读取方式 $it" },
                        failure?.line?.let { line -> "位置 第 $line 行" + (errorColumn?.let { "第 $it 列附近" } ?: "") },
                        "错误 ${failure?.message ?: fallbackMessage}",
                        "时间 ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(failure?.time ?: System.currentTimeMillis()))}",
                    ),
                )
            }
        }
    }
    if (showRaw && failure?.text != null) {
        GlassAlertDialog(
            onDismissRequest = { showRaw = false },
            title = { Text("配置原文") },
            text = {
                Text(
                    failure.text.take(20_000), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = { showRaw = false }) { Text("关闭") } },
        )
    }
    if (keyDialog && onKey != null) {
        KeyDialog(
            name = failure?.title ?: url,
            initial = url.substringAfter(";pk;", ""),
            onDismiss = { keyDialog = false },
        ) { key -> keyDialog = false; onKey(key) }
    }
}

/** 设计稿 S20「加密配置」：识别到密文又没有密钥时，输入密钥后写回地址末尾。 */
@Composable
private fun KeyDialog(name: String, initial: String, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var key by remember { mutableStateOf(initial) }
    var visible by remember { mutableStateOf(false) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Key, null) },
        title = { Text("这份配置是加密的") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (initial.isNotBlank()) "「$name」的密钥没能解开配置，核对一下再试。" else "「$name」的内容不是明文，地址里也没有带密钥。输入配置作者提供的密钥后再试一次。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextField(
                    value = key, onValueChange = { key = it.trim() },
                    label = { Text("密钥") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = if (LocalIsTv.current) TextFieldDefaults.shape else GlassFieldShape, colors = glassFieldColors(),
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (visible) "隐藏密钥" else "显示密钥")
                        }
                    },
                    isError = initial.isNotBlank(),
                    supportingText = if (initial.isNotBlank()) {
                        { Text("上次用的密钥解不开，可能不对。") }
                    } else {
                        { Text("保存到地址里，下次不再询问。") }
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (key.isNotBlank()) onSubmit(key) }, enabled = key.isNotBlank()) { Text("解密并加载") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 出错位置前后几行原文，出错行加红色竖线。 */
@Composable
private fun Snippet(text: String, line: Int) {
    val lines = text.lines()
    val from = (line - 4).coerceAtLeast(1)
    val to = (line + 3).coerceAtMost(lines.size)
    val tv = LocalIsTv.current
    val base = if (tv) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    Box(Modifier.fillMaxWidth().then(if (tv) Modifier.background(base, RoundedCornerShape(12.dp)) else Modifier.glass(RoundedCornerShape(24.dp)))) {
        Column(Modifier.padding(vertical = if (tv) 8.dp else 12.dp)) {
            for (n in from..to) {
                val bad = n == line
                Row(Modifier.fillMaxWidth().background(if (bad) MaterialTheme.colorScheme.errorContainer.copy(alpha = .5f) else base)) {
                    Box(Modifier.width(3.dp).height(20.dp).background(if (bad) MaterialTheme.colorScheme.error else base))
                    Text(
                        n.toString().padStart(4), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(horizontal = 6.dp),
                    )
                    Text(
                        lines.getOrElse(n - 1) { "" }.take(160), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}

/** 玻璃面板里的一行信息（设计稿 S01 `.li`：小字标签在上、值在下）。 */
@Composable
private fun PanelInfo(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.RowMin).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 手机的品牌字标（设计稿 S01 `.a7-word`）：88 dp 四角饼干形标记，下面是 52 sp 的「myBox」与当前仓库。 */
@Composable
private fun BrandWordmark(subtitle: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(88.dp).clip(MaterialShapes.Cookie4Sided.toShape()).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(44.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("myBox", style = WordmarkStyle.copy(fontSize = 52.sp))
            if (subtitle != null) Text(subtitle, style = PageSubtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 「myBox」字标：特粗、收紧字距（设计稿 `.a7-word`）。 */
private val WordmarkStyle = TextStyle(fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, lineHeight = 52.sp, letterSpacing = (-1.2).sp)

@Composable
private fun InfoRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun ShapedIcon(icon: ImageVector, shape: RoundedPolygon, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color, size: Int = 72) {
    Box(Modifier.size(size.dp).clip(shape.toShape()).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size((size * 0.45f).dp))
    }
}

fun relativeDay(time: Long): String {
    val days = ((startOfDay(System.currentTimeMillis()) - startOfDay(time)) / 86_400_000L).toInt()
    return when (days) {
        0 -> "今天"
        1 -> "昨天"
        2 -> "前天"
        else -> SimpleDateFormat("M 月 d 日", Locale.getDefault()).format(Date(time))
    }
}

fun relativeTime(time: Long): String = relativeDay(time) + " " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(time))

private fun startOfDay(t: Long): Long {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = t; set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    return c.timeInMillis
}

// ------------------------------------------------------------------------------------- S02 欢迎

/** 欢迎页的一种添加方式。 */
private data class AddWay(val icon: ImageVector, val shape: RoundedPolygon, val title: String, val text: String, val onClick: () -> Unit)

/**
 * 设计稿 S02：myBox 本身不提供任何内容，第一屏说清楚，再给几种把源装进来的方式。
 * 手机以输入地址为主；电视以扫码推送为主，遥控器键盘兜底。
 */
@Composable
fun WelcomeScreen(
    onInput: () -> Unit,
    onScan: () -> Unit,
    onPush: () -> Unit,
    onLibrary: () -> Unit,
    onRestore: () -> Unit,
    history: List<RecentConfig>,
    onAdd: (String) -> Unit,
    /** 电视收到手机推送的配置（设计稿 S02）：左侧换成预检结果，确认后添加。 */
    push: Incoming.Confirm? = null,
    preview: ConfigPreview? = null,
    onConfirmPush: (() -> Unit)? = null,
) {
    if (LocalIsTv.current) {
        TvWelcome(history, onAdd, onLibrary, push, preview, onConfirmPush)
        return
    }
    val ways = listOf(
        AddWay(Icons.Rounded.Link, MaterialShapes.Cookie9Sided, "输入配置地址", "TVBox 格式，支持多仓与加密配置", onInput),
        AddWay(Icons.Rounded.QrCodeScanner, MaterialShapes.Cookie9Sided, "扫码", "扫配置二维码，或扫电视上的推送码", onScan),
        AddWay(Icons.Rounded.Devices, MaterialShapes.Cookie9Sided, "从电脑推送", "同一 Wi-Fi 下用浏览器粘贴地址", onPush),
        AddWay(Icons.Rounded.Dns, MaterialShapes.Clover4Leaf, "连接 Emby / Jellyfin", "自动发现局域网里的服务器", onLibrary),
        AddWay(Icons.Rounded.Cloud, MaterialShapes.Arch, "添加 NAS 或网盘", "SMB 共享、WebDAV、AList，直接播放", onLibrary),
    )
    // 设计稿 S02 v0.7：品牌色网格氛围底，左对齐的字标与宋体大字，五种方式放在一块玻璃面板上
    val shapes = listOf(
        MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
    )
    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(null, Modifier.fillMaxSize())
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
        ) {
            Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().align(Alignment.CenterHorizontally)) {
                Spacer(Modifier.height(56.dp))
                Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).clip(MaterialShapes.Cookie4Sided.toShape()).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp))
                        }
                        Text("myBox", style = WordmarkStyle.copy(fontSize = 28.sp, lineHeight = 32.sp, letterSpacing = (-.8).sp))
                    }
                    Text("把你的片源装进来", style = FilmTitleXlStyle.copy(fontSize = 38.sp, lineHeight = 48.sp, color = MaterialTheme.colorScheme.onSurface, shadow = null), modifier = Modifier.padding(top = 6.dp))
                    Text(
                        "myBox 是播放器，本身不提供任何影视内容。添加你有权使用的配置地址或媒体服务器后就能开始看。",
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(28.dp))
                GlassPanel {
                    ways.forEachIndexed { i, w ->
                        if (i > 0) PanelDivider()
                        Row(
                            Modifier.fillMaxWidth().clickable(onClick = w.onClick).heightIn(min = 68.dp).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            val (bg, fg) = shapes[i % shapes.size]
                            ShapedIcon(w.icon, w.shape, bg, fg, 44)
                            Column(Modifier.weight(1f)) {
                                Text(w.title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp), fontWeight = FontWeight.Medium)
                                Text(w.text, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (history.isNotEmpty()) {
                    Text(
                        "最近用过", style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp), fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 22.dp, bottom = 10.dp),
                    )
                    GlassPanel {
                        history.take(3).forEachIndexed { i, h ->
                            if (i > 0) PanelDivider()
                            Row(
                                Modifier.fillMaxWidth().clickable { onAdd(h.url) }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.History, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(18.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(h.url, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.Medium)
                                    if (h.name.isNotBlank()) Text(h.name, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                TextButton(onClick = onRestore, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 16.dp).height(48.dp)) {
                    Icon(Icons.Rounded.SettingsBackupRestore, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("从备份恢复")
                }
            }
        }
    }
}

/** 推送配置的预检结果（设计稿 S02：线路数、站点数、是否需要爬虫包）。 */
@Composable
private fun TvPreviewCard(preview: ConfigPreview?) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (preview == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LoadingIndicator(Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("正在预检…", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (preview.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Error, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(8.dp))
                    Text("预检未通过", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                }
                Text(preview.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("预检通过", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.weight(1f))
                    Text("%.1f s".format(preview.elapsedMs / 1000.0), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (preview.lines.isNotEmpty()) Text("多仓订阅，${preview.lines.size} 条线路", style = MaterialTheme.typography.bodySmall)
                Text(
                    "${preview.siteCount} 个站点，${preview.liveCount} 个直播源，${preview.parseCount} 个解析",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                preview.spider?.let { Text("需要爬虫包 $it", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

/** 本机管理页地址（电视二维码编码的内容，规范 §8.8：http://<局域网 IP>:<当前端口>/）。 */
fun pushAddress(): String = LocalEndpoint.baseUrl(local = false) + "/"

/** 电视欢迎页：二维码常驻左侧，键盘在右侧（设计稿 S02 电视）。 */
@Composable
private fun TvWelcome(
    history: List<RecentConfig>,
    onAdd: (String) -> Unit,
    onLibrary: () -> Unit,
    push: Incoming.Confirm?,
    preview: ConfigPreview?,
    onConfirmPush: (() -> Unit)?,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var historyOpen by remember { mutableStateOf(false) }
    val address = pushAddress()
    Row(Modifier.fillMaxSize().brandBackground().padding(horizontal = 48.dp, vertical = 27.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            BrandMark(size = 64)
            Spacer(Modifier.height(16.dp))
            if (push != null) {
                // 设计稿 S02：收到推送后左侧换成预检结果，按确认即添加
                Text("收到「${push.from}」推送的配置", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    push.change.url,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(14.dp))
                TvPreviewCard(preview)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = { onConfirmPush?.invoke() },
                        enabled = preview != null && preview.error == null && onConfirmPush != null,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("确认添加")
                    }
                    KeyHint("确认", "添加这个配置")
                }
            } else {
                Text("用手机扫码，把源推过来", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "myBox 不提供任何影视内容。手机和电视连同一个 Wi-Fi，扫下面的码，在打开的网页里粘贴配置地址。",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 420.dp),
                )
                Spacer(Modifier.height(16.dp))
                Surface(shape = RoundedCornerShape(16.dp), color = androidx.compose.ui.graphics.Color.White) {
                    QrCode(address, Modifier.size(200.dp).padding(10.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text("或在浏览器打开 ${address.removePrefix("http://").trimEnd('/')}", style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    LoadingIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("等待推送", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = onLibrary, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.Dns, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("连接 Emby / Jellyfin")
            }
        }
        Spacer(Modifier.width(32.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text("没有手机？用遥控器输入", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            Box {
                RemoteKeyboard(
                    value = text, onValueChange = { text = it },
                    onSubmit = { if (text.isNotBlank()) onAdd(text.trim()) },
                    onHistory = if (history.isNotEmpty()) ({ historyOpen = true }) else null,
                )
                DropdownMenu(historyOpen, onDismissRequest = { historyOpen = false }) {
                    history.forEach { h ->
                        DropdownMenuItem(
                            text = { Text(h.url, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = { historyOpen = false; text = h.url },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                KeyHint("确认", "输入")
                KeyHint("返回", "删除一个字符")
                KeyHint("菜单", "从历史地址选择")
            }
        }
    }
}

/** 「从电脑推送」：本机管理页的二维码与地址（同一 Wi-Fi 下的浏览器打开）。 */
@Composable
fun PushDialog(onDismiss: () -> Unit) {
    val address = pushAddress()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("从电脑或其它手机推送") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("连同一个 Wi-Fi，用浏览器打开下面的地址，粘贴配置地址后推送到这台设备。", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(16.dp))
                Surface(shape = RoundedCornerShape(12.dp), color = androidx.compose.ui.graphics.Color.White) {
                    QrCode(address, Modifier.size(180.dp).padding(8.dp))
                }
                Spacer(Modifier.height(12.dp))
                Text(address, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("好") } },
    )
}
