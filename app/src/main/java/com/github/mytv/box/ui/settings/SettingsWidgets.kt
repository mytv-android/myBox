package com.github.mytv.box.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.data.LiveApiRepository
import com.github.mytv.box.data.MediaFacts
import com.github.mytv.box.data.PaletteChoice
import com.github.mytv.box.data.PlayerSettings
import com.github.mytv.box.data.VideoTagEngine
import com.github.mytv.box.tvbox.danmaku.DanmakuSettings
import com.github.mytv.box.ui.components.AppIcon
import com.github.mytv.box.ui.player.VideoTagRow
import com.github.mytv.box.ui.theme.BrandSeed
import com.github.mytv.box.ui.theme.LocalCoverSeed
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.appColorScheme
import com.github.mytv.box.ui.theme.seedColorScheme
import com.github.mytv.box.ui.theme.useDarkTheme
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.update.UpdateUiState

// ---------------------------------------------------------------- 外观预览

/** 色板：四个圆点（主色、主色容器、次色、第三色）。 */
@Composable
private fun SchemeDots(primary: Color, container: Color, secondary: Color, tertiary: Color, size: Int = 18) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(primary, container, secondary, tertiary).forEach { c ->
            Box(Modifier.size(size.dp).clip(CircleShape).background(c))
        }
    }
}

/** 「主题色从哪里来」的三张卡片里的色板预览：选项本身就是预览（设计稿 S18）。 */
@Composable
fun ColorSourceSwatch(source: ColorSource, app: AppSettings) {
    val context = LocalContext.current
    val dark = context.useDarkTheme(app)
    val cover = LocalCoverSeed.current ?: BrandSeed
    val scheme = remember(source, app.palette, app.pureBlack, dark, cover) {
        appColorScheme(context, app.copy(colorSource = source), dark, cover)
    }
    Box(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(scheme.surfaceContainerHigh).padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        SchemeDots(scheme.primary, scheme.primaryContainer, scheme.secondary, scheme.tertiary, size = 16)
    }
}

/** 取色风格的预览：同一个种子色按四种 PaletteStyle 出的配色。 */
@Composable
fun PaletteSwatch(palette: PaletteChoice, app: AppSettings) {
    val context = LocalContext.current
    val dark = context.useDarkTheme(app)
    val seed = if (app.colorSource == ColorSource.Cover) LocalCoverSeed.current ?: BrandSeed else BrandSeed
    val scheme = remember(palette, seed, dark) { seedColorScheme(seed, dark, palette) }
    SchemeDots(scheme.primary, scheme.primaryContainer, scheme.secondary, scheme.tertiary)
}

// ---------------------------------------------------------------- 字幕与弹幕预览

private val previewDanmaku = listOf("司机快跑", "这个电话太吓人了", "前方高能", "名场面来了", "哈哈哈哈哈", "BGM 好评", "第三次看了")

/**
 * 字幕与弹幕的实时预览（设计稿 S18）：字号、偏移、行数、不透明度、速度、字号倍率、随机颜色、显示区域都反映在这里。
 * 画面按 16:9 缩小，字号按「预览宽度 / 典型屏幕宽度」等比例缩放。
 */
@Composable
fun SubtitleDanmakuPreview(player: PlayerSettings) {
    val d = player.danmaku
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1E2A38), Color(0xFF3B2A3F), Color(0xFF0F1419)))),
    ) {
        val scale = (maxWidth.value / 640f).coerceIn(0.45f, 1.2f)
        val rowHeight = (30 * d.sizeScale * scale).coerceAtLeast(12f)
        val rows = when (d.area) {
            DanmakuArea.Lines -> d.maxLine
            DanmakuArea.Half -> ((maxHeight.value / 2) / rowHeight).toInt()
            DanmakuArea.Full -> ((maxHeight.value * 0.8f) / rowHeight).toInt()
        }.coerceIn(1, 15)
        if (d.open) {
            val transition = rememberInfiniteTransition(label = "danmaku")
            // 速度倍率越大越慢：一屏滚完的时间正比于倍率
            val duration = (6000 * d.speed).toInt().coerceIn(2500, 16000)
            val progress by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(duration, easing = LinearEasing), RepeatMode.Restart), label = "x")
            val width = maxWidth.value
            repeat(rows) { row ->
                val text = previewDanmaku[row % previewDanmaku.size]
                val color = if (d.randomColor) Color(0xFF000000L or DanmakuSettings.RANDOM_PALETTE[(row * 5 + 3) % DanmakuSettings.RANDOM_PALETTE.size].toLong()) else Color.White
                val offset = (row * 0.37f) % 1f
                val x = width - ((progress + offset) % 1f) * (width * 1.6f)
                Text(
                    text, color = color.copy(alpha = d.alpha), fontSize = (22 * d.sizeScale * scale).sp, maxLines = 1,
                    modifier = Modifier.offset(x = x.dp, y = (8 + row * rowHeight).dp),
                )
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = (14 * scale).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "电话那头报出了他的名字。",
                color = Color.White, fontSize = (SettingsSummary.subtitleSp(player.subtitleSize) * 1.4f * scale).sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
        if (player.subtitleDelayMs != 0L) {
            Text(
                "字幕 ${SettingsSummary.delayLabel(player.subtitleDelayMs)}",
                color = Color.White, fontSize = 11.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 视频标签预览

/** 预览里用的示例参数：4K、HDR10、HEVC、DDP 5.1、60 帧、硬解。 */
private val PreviewFacts = MediaFacts(
    width = 3840, height = 2160, videoMime = "video/hevc", audioMime = "audio/eac3",
    colorTransfer = 6, frameRate = 60f, audioChannels = 6, hardwareDecode = true,
)

private const val PreviewTagText = "4K UHD BluRay HEVC HDR10 DDP5.1 60fps 中字"

/**
 * 视频标签预览（设计稿「视频标签样式」）：样式、大小和各个标签开关实时反映在这张 16:9 的画面上。
 * 参数是固定的示例，不看当前播的是什么。
 */
@Composable
fun VideoTagPreview(ui: SettingsUiState, player: PlayerSettings) {
    val prefs = player.videoTags
    val tags = remember(ui.videoTags, prefs, ui.tagGroups) {
        if (!prefs.enabled) emptyList() else VideoTagEngine.tags(
            catalog = ui.videoTags.catalog,
            matcher = ui.videoTags.matcher,
            texts = listOf(PreviewTagText),
            facts = PreviewFacts,
            disabledGroups = prefs.disabledGroups,
        )
    }
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF18212B), Color(0xFF2B2433), Color(0xFF0D1117)))),
    ) {
        if (!prefs.enabled) {
            Text(
                "视频标签已关闭", color = Color.White.copy(alpha = .8f),
                modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .35f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        } else {
            VideoTagRow(
                tags, prefs.style, prefs.size,
                Modifier.align(Alignment.BottomStart).padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 解析报告

/** 每个解析最近 20 次的成功率和平均耗时（`parse_stats`）；连续失败 3 次的标成「暂时靠后」。 */
@Composable
fun ParseReportCard(ui: SettingsUiState, env: SettingsEnv) {
    val parses = ui.readyConfig?.parses.orEmpty()
    val names = (parses.map { it.name } + ui.parseStats.keys).distinct()
    SettingsCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (names.isEmpty()) {
                Text("当前配置没有解析，也还没有解析记录。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            names.forEach { name ->
                val stat = ui.parseStats[name]
                val type = parses.firstOrNull { it.name == name }?.type
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            when {
                                stat == null || stat.count == 0 -> "还没用过"
                                else -> "成功 ${(stat.successRate * 100).toInt()}% · 平均 ${stat.avgMs} ms · ${stat.count} 次"
                            },
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (stat != null && stat.count > 0) {
                        LinearProgressIndicator(
                            progress = { stat.successRate }, modifier = Modifier.fillMaxWidth(),
                            color = if (stat.failureStreak >= com.github.mytv.box.data.ParseStat.FAILING_STREAK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    val note = listOfNotNull(
                        type?.let { SettingsItems.parseTypeLabel(it) } ?: "配置里已经没有这个解析",
                        "连续失败 ${stat?.failureStreak} 次，暂时排在后面".takeIf { (stat?.failureStreak ?: 0) >= com.github.mytv.box.data.ParseStat.FAILING_STREAK },
                        "默认".takeIf { name == ui.player.parseDefault },
                    ).joinToString(" · ")
                    Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 缓存与存储

@Composable
fun StorageCard(ui: SettingsUiState, env: SettingsEnv) {
    LaunchedEffect(Unit) { env.vm.refreshStorage() }
    SettingsCard {
        Column(Modifier.padding(vertical = 8.dp)) {
            if (ui.storage.isEmpty()) {
                Text("正在计算…", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
                return@Column
            }
            val free = remember { env.vm.container.torrent.freeSpace() }
            ui.storage.filter { it.clearable }.forEachIndexed { i, e ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(e.title, style = MaterialTheme.typography.bodyLarge)
                        Text(e.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(e.size?.let { SettingsItems.formatSize(it) } ?: "…", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
                    TextButton(
                        onClick = { env.showDialog(SettingsDialog.ConfirmClear(e)) },
                        enabled = (e.size ?: 0) > 0,
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) { Text("清理") }
                }
            }
            Text(
                "设备剩余空间 ${SettingsItems.formatSize(free)}",
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- 直播地址

@Composable
fun LiveSourcesCard(ui: SettingsUiState, env: SettingsEnv) {
    val configLives = ui.readyConfig?.lives.orEmpty()
    SettingsCard {
        Column(Modifier.padding(vertical = 8.dp)) {
            val pushed = ui.liveApiUrl
            if (configLives.isEmpty() && ui.userLives.isEmpty() && pushed == null) {
                Text("还没有直播源。可以填一个 m3u / txt 频道列表地址。", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
            }
            // 推送来的直播地址（live_api_url）替换配置里的直播源：配置里的照常列出但标明没在用
            if (pushed != null) {
                SourceLine(LiveApiRepository.nameOf(pushed), joinDot("推送的，替换了配置里的", hostOf(pushed))) {
                    env.vm.launch { liveApi.clear() }
                }
            }
            configLives.forEach { live ->
                // 内联频道（没有 url）不显示地址
                SourceLine(live.name.ifBlank { "直播" }, joinDot("来自配置", if (pushed != null) "没在用" else "", hostOf(live.url)), null)
            }
            ui.userLives.forEach { live ->
                SourceLine(live.name, joinDot("自己添加", hostOf(live.url))) {
                    env.vm.launch { userLives.remove(live.url) }
                }
            }
            TextButton(
                onClick = { env.showDialog(SettingsDialog.AddLive) },
                modifier = Modifier.padding(horizontal = 8.dp).tvFocus(RoundedCornerShape(50)),
            ) {
                Icon(Icons.Rounded.Add, null)
                Text("  添加直播地址")
            }
        }
    }
}

@Composable
private fun SourceLine(title: String, subtitle: String, onDelete: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Delete, "删除") }
        } else {
            Spacer(Modifier.width(48.dp))
        }
    }
}

private fun hostOf(url: String): String = url.substringAfter("://").substringBefore('/').substringBefore('?').ifBlank { url.take(40) }

private fun joinDot(vararg parts: String): String = parts.filter { it.isNotBlank() }.joinToString(" · ")

// ---------------------------------------------------------------- 关于与更新

@Composable
fun AboutHeader() {
    Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(if (LocalIsTv.current) 72.dp else 88.dp)
        Spacer(Modifier.height(10.dp))
        Text("myBox", style = MaterialTheme.typography.headlineSmall)
        Text(
            "版本 ${BuildConfig.VERSION_NAME}（构建 ${BuildConfig.VERSION_CODE}）" + if (BuildConfig.DEBUG) " · 调试版" else "",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text("兼容 TVBox 配置的影视聚合播放器", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 应用内更新（设计稿 S22）：检查 → 下载并校验 → 安装。 */
@Composable
fun UpdateCard(ui: SettingsUiState, env: SettingsEnv) {
    val updates = env.vm.container.updates
    val context = LocalContext.current
    val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
    SettingsCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            UpdatePanel(
                ui.update,
                onCheck = updates::check,
                onDownload = updates::download,
                onInstall = { updates.install() },
                onCancel = updates::cancelDownload,
                onOpenRelease = { url ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                },
                onOpenExported = updates::openExported,
                onCopyPath = { path ->
                    runCatching {
                        clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("安装包路径", path))
                    }
                },
                onExportUsb = updates::exportToUsb,
                hasUsb = updates.hasUsb(),
            )
        }
    }
}

@Composable
fun UpdatePanel(
    state: UpdateUiState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit = {},
    onOpenRelease: (String) -> Unit = {},
    onOpenExported: (String) -> Unit = {},
    onCopyPath: (String) -> Unit = {},
    onExportUsb: () -> Unit = {},
    hasUsb: Boolean = false,
) {
    val focus = Modifier.tvFocus(RoundedCornerShape(50))
    when (state) {
        UpdateUiState.Disabled -> Text("调试版不检查更新：包名和签名都和正式版不同。", style = MaterialTheme.typography.bodyMedium)
        UpdateUiState.Idle -> Button(onClick = onCheck, modifier = focus) { Icon(Icons.Rounded.SystemUpdate, null); Text("  检查更新") }
        UpdateUiState.Checking -> { Text("正在检查…"); LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
        is UpdateUiState.UpToDate -> {
            Text("已是最新版本（最新发布 ${state.versionName}.${state.versionCode}）")
            OutlinedButton(onClick = onCheck, modifier = focus) { Text("重新检查") }
        }
        is UpdateUiState.Available -> {
            val m = state.check.manifest
            Text("发现新版本 ${m.versionName}（构建 ${m.versionCode}）", style = MaterialTheme.typography.titleSmall)
            // 设计稿 S22：发布日期、按本机 CPU 选中的安装包、下载大小
            Text(
                listOfNotNull(
                    "%.1f MB".format(state.check.asset.size / 1048576.0),
                    publishDate(m.publishedAt)?.let { "$it 发布" },
                    state.check.abi?.let { "$it 安装包" } ?: "通用安装包",
                ).joinToString("，"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            m.notes.filter { it.isNotBlank() }.take(5).forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDownload, modifier = focus) { Text("下载并安装") }
                TextButton(onClick = { onOpenRelease(state.check.releaseUrl) }, modifier = focus) {
                    Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Text("  发布页")
                }
            }
        }
        is UpdateUiState.Downloading -> {
            val p = if (state.total > 0) state.read.toFloat() / state.total else 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("正在下载 ${(p * 100).toInt()}%（${state.read / 1048576} / ${state.total / 1048576} MB）", Modifier.weight(1f))
                TextButton(onClick = onCancel, modifier = focus) { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)); Text("  取消") }
            }
            LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateUiState.Verifying -> {
            Text("正在校验安装包")
            LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            Text("SHA-256、文件大小、最低系统版本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        is UpdateUiState.ReadyToInstall -> {
            Text("已下载并校验通过")
            if (state.message.isNotBlank()) Text(state.message, style = MaterialTheme.typography.bodySmall)
            Button(onClick = onInstall, modifier = focus) { Text("安装") }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Text(
                    "首次安装需要在系统设置里允许 myBox「安装未知应用」，授权后回来会自动继续安装。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is UpdateUiState.Failed -> {
            Text(state.message, color = MaterialTheme.colorScheme.error)
            state.durationMs?.let {
                Text("检查用了 ${"%.1f".format(it / 1000.0)} 秒", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            state.exportedPath?.let { path ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { onCopyPath(path) }) { Text("复制路径") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onOpenExported(path) }, modifier = focus) { Text("用文件管理器打开") }
                    OutlinedButton(onClick = onExportUsb, enabled = hasUsb, modifier = focus) {
                        Text(if (hasUsb) "导出到 U 盘" else "插上 U 盘后可选")
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = when (state.retry) {
                        is UpdateUiState.ReadyToInstall -> onInstall
                        is UpdateUiState.Available -> onDownload
                        else -> onCheck
                    },
                    modifier = focus,
                    colors = ButtonDefaults.outlinedButtonColors(),
                ) { Text("重试") }
                state.releaseUrl?.let { url ->
                    TextButton(onClick = { onOpenRelease(url) }, modifier = focus) {
                        Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp)); Text("  在浏览器打开发布页")
                    }
                }
                if (state.canOpenSettings) {
                    OutlinedButton(onClick = onInstall, modifier = focus) { Text("去系统设置") }
                }
            }
        }
    }
}

/** update.json 的 publishedAt（ISO 8601）→「12 月 7 日」；解析不了就原样显示日期部分。 */
private fun publishDate(iso: String): String? {
    val date = iso.take(10)
    if (date.length != 10) return date.takeIf { it.isNotBlank() }
    val parts = date.split('-')
    if (parts.size != 3) return date
    val month = parts[1].toIntOrNull() ?: return date
    val day = parts[2].toIntOrNull() ?: return date
    return "$month 月 $day 日"
}

/** 镜像逐线路延迟表（设计稿 S22）：自动测速 / 手动线路排序、能不能代理检查更新、重新测速。 */
@Composable
fun MirrorLatencyCard(env: SettingsEnv) {
    val updates = env.vm.container.updates
    val table by updates.mirrors.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        if (table.entries.isEmpty() && !table.loading) updates.refreshMirrors()
    }
    val tv = LocalIsTv.current
    SettingsCard(tvPlain = true) { Column(Modifier.fillMaxWidth().padding(horizontal = if (tv) 16.dp else 20.dp, vertical = if (tv) 8.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (table.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("正在同时测速所有线路…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        table.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        table.entries.forEach { m ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.label, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        when {
                            !m.canDownload -> "只代理 raw 文件，不能下载安装包"
                            !m.canCheckUpdates -> "只加速下载，检查更新走其他线路"
                            else -> "检查更新和下载都可用"
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    m.latencyMs?.let { "$it ms" } ?: if (m.timedOut) "超时" else "不可用",
                    style = MaterialTheme.typography.labelLarge,
                    color = when {
                        m.latencyMs == null && m.timedOut -> MaterialTheme.colorScheme.error
                        m.latencyMs != null && m.latencyMs!! > 1000 -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (table.at > 0) "测速结果保留 5 分钟，线路表 6 小时更新一次" else "还没有测速结果",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = updates::refreshMirrors, enabled = !table.loading, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Text("重新测速")
            }
        }
    } }
}

/** 色块小方格（电视右栏的取值预览用）。 */
@Composable
fun ValuePreviewBox(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp)) { content() }
}

/** 占满父布局的空白（电视右栏没有可选值时）。 */
@Composable
fun EmptyPane(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
