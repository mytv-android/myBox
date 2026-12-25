package com.github.mytv.box.ui.library.scrape

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.AppContainer
import com.github.mytv.box.library.MediaPrefs
import com.github.mytv.box.library.db.LibraryRootEntity
import com.github.mytv.box.library.scan.NfoPlan
import com.github.mytv.box.library.scan.ScanItemStatus
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaKind
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.scrape.LibraryContentType
import com.github.mytv.box.media.scrape.ScanPhase
import com.github.mytv.box.media.scrape.ScrapeThrottle
import com.github.mytv.box.media.scrape.TmdbClient
import com.github.mytv.box.media.scrape.TmdbConfig
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.LibraryMatchRoute
import com.github.mytv.box.ui.library.LibraryNfoRoute
import com.github.mytv.box.ui.library.LibraryScanRoute
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.library.LibrarySetupRoute
import com.github.mytv.box.ui.library.LibraryUnmatchedRoute
import com.github.mytv.box.ui.library.LibraryWallRoute
import com.github.mytv.box.ui.library.common.EmptyHint
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.GlassSegmented
import com.github.mytv.box.ui.library.common.LibDivider
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.ListIcon
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.SourceTag
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.pageInset
import com.github.mytv.box.ui.library.common.pagePadding
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 粗数一下目录里有多少个视频（设置页「找到 186 个视频」）；最多看 3000 个目录。 */
private suspend fun countVideos(fs: MediaFileSystem, root: String, ignore: List<String>, onProgress: (Int) -> Unit): Int = withContext(Dispatchers.IO) {
    var count = 0
    var dirs = 0
    val queue = ArrayDeque(listOf(root to 0))
    while (queue.isNotEmpty() && dirs < 3000) {
        val (dir, depth) = queue.removeFirst()
        dirs++
        val entries = runCatching { fs.list(dir).entries }.getOrDefault(emptyList())
        for (e in entries) {
            if (e.isHidden) continue
            if (e.isDirectory) {
                // 「浏览全部」只是浏览入口，不是真实目录，别把它和常见目录重复数一遍
                if (e.extra["virtual"] == "1") continue
                if (depth < 8 && !MediaFiles.isIgnoredDirectory(e.name, ignore)) queue += e.path to depth + 1
            } else if (e.kind == MediaKind.Video && !MediaFiles.isIgnoredVideo(e.name, ignore)) {
                count++
            }
        }
        onProgress(count)
    }
    count
}

// ============================================================================================ 第一次整理

/** S21「把这个文件夹整理成影视库」：三个问题问完就开始。 */
@Composable
fun LibrarySetupScreen(container: AppContainer, nav: Navigator, route: LibrarySetupRoute) {
    val repo = container.media.library
    val scope = rememberCoroutineScope()
    val existing by produceState<LibraryRootEntity?>(null, route) { value = repo.rootsFor(route.driveId).firstOrNull { it.path == MediaPaths.normalize(route.path) } }
    val drive by produceState<com.github.mytv.box.library.drive.Drive?>(null, route.driveId) { value = container.media.drives.drive(route.driveId) }
    val hasTmdb by produceState<Boolean?>(null) { value = repo.hasTmdb() }
    val mediaPrefs by produceState<MediaPrefs?>(null) { value = container.media.settings.current() }
    val writeReason by produceState<String?>("正在测试写入权限…", route) { value = repo.writableReason(route.driveId, route.path) }
    var found by remember { mutableIntStateOf(-1) }
    var counting by remember { mutableStateOf(true) }
    LaunchedEffect(route) {
        val fs = runCatching { container.media.drives.fileSystem(route.driveId) }.getOrNull()
        if (fs != null) {
            val ignore = container.media.settings.current().ignoreWords.split(',', '，', ' ').filter { it.isNotBlank() }
            found = countVideos(fs, route.path, ignore) { found = it }
        }
        counting = false
    }
    val defaultName = MediaPaths.name(route.path).ifEmpty { drive?.name ?: "影视库" }
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(LibraryContentType.Mixed.name) }
    var useNfo by rememberSaveable { mutableStateOf(true) }
    var useTmdb by rememberSaveable { mutableStateOf(true) }
    var useDouban by rememberSaveable { mutableStateOf(true) }
    var useBangumi by rememberSaveable { mutableStateOf(true) }
    var priority by rememberSaveable { mutableStateOf("nfo,tmdb,douban,bangumi") }
    var writeNfo by rememberSaveable { mutableStateOf(false) }
    var autoScan by rememberSaveable { mutableStateOf(true) }
    var removing by remember { mutableStateOf(false) }
    LaunchedEffect(mediaPrefs) {
        mediaPrefs?.let { useDouban = it.scrapeDouban; useBangumi = it.scrapeBangumi; priority = it.scrapePriority }
    }
    LaunchedEffect(existing) {
        existing?.let { r -> name = r.name; type = r.contentType; useNfo = r.useNfo; useTmdb = r.useTmdb; writeNfo = r.writeNfo; autoScan = r.autoScan }
    }

    val tv = LocalIsTv.current
    LibraryPage(if (existing != null) "影视库设置" else "整理成影视库", nav::back, subtitle = listOfNotNull(drive?.name, route.path).joinToString(" ")) { padding ->
        val gutter = horizontalGutter()
        // 手机（设计稿 S21「第一次整理」）：每个问题的选项拼成一张玻璃面板，说明文字对齐 24 dp 页边距
        val textInset = Modifier.padding(horizontal = phoneDp(8.dp))
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp))) {
            item {
                Column(Modifier.widthIn(max = 680.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "把「${name.ifBlank { defaultName }}」整理成影视库",
                        style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
                        modifier = textInset,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = textInset) {
                        if (counting) CircularWavyProgressIndicator(Modifier.size(16.dp).padding(end = 4.dp))
                        Text(
                            (if (found >= 0) "找到 $found 个视频${if (counting) "，还在数" else ""}。" else "正在数视频…") + "刮削只读文件名和已有的 NFO，不会改动、移动或重命名你的文件。",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    LibTextField(name, { name = it }, singleLine = true, label = { Text("名称") }, placeholder = { Text(defaultName) }, modifier = Modifier.fillMaxWidth().padding(top = phoneDp(8.dp)))

                    SectionTitle("里面放的是")
                    val types = listOf(
                        LibraryContentType.Mixed to "自动判断",
                        LibraryContentType.Movies to "电影",
                        LibraryContentType.Shows to "剧集",
                        LibraryContentType.Animation to "动画",
                    )
                    if (tv) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            types.forEachIndexed { i, (t, label) -> SegmentedButton(type == t.name, { type = t.name }, SegmentedButtonDefaults.itemShape(i, types.size)) { Text(label) } }
                        }
                    } else {
                        GlassSegmented(types.map { it.second }, types.indexOfFirst { it.first.name == type }.coerceAtLeast(0), { type = types[it].first.name }, Modifier.fillMaxWidth(), fill = true)
                    }
                    Text("自动判断时，有 S01E02、「第 2 集」这类写法或 Season 文件夹的算剧集，其余算电影。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = textInset)

                    SectionTitle("从哪里查")
                    GroupPanel {
                        CheckRow("已有的 NFO", "Kodi、Emby、Jellyfin 整理过的 .nfo 永远第一个读", useNfo) { useNfo = it }
                        LibDivider()
                        CheckRow(
                            "TMDB", if (hasTmdb == true) "补全海报、简介、演职员和评分" else "还没有填 TMDB 密钥，只按文件名和 NFO 认", useTmdb && hasTmdb == true, enabled = hasTmdb == true,
                        ) { useTmdb = it }
                        if (hasTmdb == false) TextButton(onClick = { nav.open(LibrarySettingsRoute) }, modifier = Modifier.padding(start = phoneDp(70.dp))) { Text("去填 TMDB 密钥") }
                        LibDivider()
                        CheckRow("豆瓣", "中文简介、评分和主演；没有公开接口，每 3 秒最多查一次", useDouban) { useDouban = it }
                        LibDivider()
                        CheckRow("Bangumi（动画）", "只查动画，按 Bangumi 编号取信息", useBangumi) { useBangumi = it }
                    }

                    SectionTitle("结果存在哪里")
                    GroupPanel {
                        RadioRow("只存在这台设备", "NAS 上什么都不写", !writeNfo) { writeNfo = false }
                        LibDivider()
                        RadioRow(
                            "同时写到 NAS 上",
                            writeReason?.let { "不能写：$it" } ?: "视频旁边放 .nfo 和海报，Emby、Jellyfin、Kodi 都能读；别人写的 NFO 不碰",
                            writeNfo, enabled = writeReason == null,
                        ) { writeNfo = true }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = if (tv) 8.dp else 14.dp).phoneGlass().padding(horizontal = phoneDp(20.dp), vertical = phoneDp(12.dp)),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("以后自动刮削新文件", style = MaterialTheme.typography.bodyLarge)
                            Text("打开这个位置时检查；每天夜里再查一次", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(autoScan, { autoScan = it })
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                container.media.settings.setScrapeSources(useDouban, useBangumi, priority)
                                val id = repo.addRoot(
                                    route.driveId, route.path, name.trim().ifEmpty { defaultName }, LibraryContentType.valueOf(type),
                                    writeNfo = writeNfo && writeReason == null, autoScan = autoScan, useNfo = useNfo, useTmdb = useTmdb && hasTmdb == true,
                                )
                                repo.scan(id, force = existing != null)
                                nav.replace(LibraryScanRoute(id))
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp).then(if (tv) Modifier else Modifier.height(56.dp)),
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (existing != null) "保存并重新刮削" else if (found > 0) "开始刮削 $found 个视频" else "开始刮削")
                    }
                    if (existing != null) {
                        TextButton(onClick = { removing = true }) {
                            Icon(Icons.Rounded.Delete, null)
                            Spacer(Modifier.width(6.dp))
                            Text("不再作为影视库")
                        }
                    }
                }
            }
        }
    }
    if (removing) {
        GlassAlertDialog(
            onDismissRequest = { removing = false },
            title = { Text("不再作为影视库？") },
            text = { Text("海报墙里这个文件夹的影片会移除，文件夹视图和 NAS 上的文件都不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    removing = false
                    scope.launch { existing?.let { repo.removeRoot(it.id, removeItems = true) }; nav.back() }
                }) { Text("移除") }
            },
            dismissButton = { TextButton(onClick = { removing = false }) { Text("取消") } },
        )
    }
}

/**
 * 手机：几行拼成一张玻璃面板；电视：直接放进外面的 Column，行距和原来一样。
 */
@Composable
private fun ColumnScope.GroupPanel(content: @Composable ColumnScope.() -> Unit) {
    if (LocalIsTv.current) content() else GlassPanel(content = content)
}

@Composable
private fun CheckRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    FocusListRow(title = title, subtitle = subtitle, leading = { Checkbox(checked, null, enabled = enabled) }, dimmed = !enabled, onClick = { if (enabled) onChange(!checked) })
}

@Composable
private fun RadioRow(title: String, subtitle: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    FocusListRow(title = title, subtitle = subtitle, leading = { RadioButton(selected, null, enabled = enabled) }, dimmed = !enabled, selected = selected, onClick = { if (enabled) onClick() })
}

// ============================================================================================ 刮削进度

/** S21「刮削进度」：可以离开这一页，后台继续。每一行写明结果来自哪几个数据源。 */
@Composable
fun LibraryScanScreen(container: AppContainer, nav: Navigator, route: LibraryScanRoute) {
    val repo = container.media.library
    val scans by repo.scans.collectAsState()
    val unmatched by container.media.store.observeUnmatched().collectAsState(initial = emptyList())
    val root by produceState<LibraryRootEntity?>(null, route.rootId) { value = repo.root(route.rootId) }
    val s = scans[route.rootId]
    val running = s?.running == true
    var throttle by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(running) {
        if (!running) {
            throttle = null
            return@LaunchedEffect
        }
        while (true) {
            throttle = ScrapeThrottle.message()
            delay(1_000)
        }
    }

    LibraryPage(
        if (running) "正在刮削" else if (s?.phase == ScanPhase.Done) "刮削完成" else "刮削",
        nav::back,
        subtitle = s?.title ?: root?.name,
        actions = {
            if (running) PageAction(Icons.Rounded.Pause, "暂停", onClick = { repo.pause(route.rootId) })
            else PageAction(Icons.Rounded.PlayArrow, if (s?.paused == true) "继续" else "检查新文件", onClick = { repo.scan(route.rootId) })
        },
    ) { padding ->
        val gutter = horizontalGutter()
        val tv = LocalIsTv.current
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter - 8.dp, vertical = 8.dp))) {
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    when {
                        s == null -> Text(root?.lastScanSummary?.let { "上次：$it（${Fmt.relative(root!!.lastScanAt)}）" } ?: "还没有刮削过", style = MaterialTheme.typography.bodyMedium)
                        s.phase == ScanPhase.Walking && running -> Text("正在查找视频…${s.current?.let { " $it" } ?: ""}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        else -> Text("${s.title}，已处理 ${s.done} / ${s.total}" + if (s.paused) "，已暂停" else "", style = MaterialTheme.typography.bodyMedium)
                    }
                    if (s != null) {
                        LinearProgressIndicator(
                            progress = { if (s.total > 0) s.done.toFloat() / s.total else if (s.phase == ScanPhase.Done) 1f else 0f },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                        s.current?.takeIf { running && s.phase != ScanPhase.Walking }?.let {
                            Text("正在查 $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Counter(s.matched, "已认出", MaterialTheme.colorScheme.primary)
                            Counter(s.ambiguous, "待确认", MaterialTheme.colorScheme.tertiary)
                            Counter(s.notFound, "没找到", MaterialTheme.colorScheme.onSurfaceVariant)
                            Counter(s.errors, "出错", MaterialTheme.colorScheme.error)
                        }
                        throttle?.let { msg ->
                            // 手机（设计稿 `.scr-banner`）：限流提示是一条 22 dp 圆角的玻璃横幅
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = if (tv) 8.dp else 12.dp).then(
                                    if (tv) Modifier else Modifier.fillMaxWidth().phoneGlass(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                                ),
                            ) {
                                Icon(Icons.Rounded.HourglassTop, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.tertiary)
                                Spacer(Modifier.width(6.dp))
                                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                            }
                        }
                        s.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
                        s.report?.let { r ->
                            Text(
                                "共 ${r.videoFiles} 个视频：电影 ${r.movies} 部，剧集 ${r.shows} 部（${r.episodes} 集），没变的 ${r.unchanged} 个" + if (r.removed > 0) "，移除 ${r.removed} 个已删除的文件" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 12.dp)) {
                        if (unmatched.isNotEmpty()) {
                            FilledTonalButton(onClick = { nav.open(LibraryMatchRoute(unmatched.first().id)) }) {
                                Icon(Icons.Rounded.Checklist, null)
                                Spacer(Modifier.width(6.dp))
                                Text("处理 ${unmatched.size} 个待确认")
                            }
                        }
                        if (!running) {
                            TextButton(onClick = { nav.open(LibraryWallRoute(route.rootId, root?.name ?: "影视库")) }) { Text("查看影视库") }
                            TextButton(onClick = { root?.let { nav.open(LibrarySetupRoute(it.driveId, it.path)) } }) { Text("设置") }
                        }
                    }
                }
            }
            val events = s?.events.orEmpty()
            itemsIndexed(events) { i, e ->
                val (icon, tint) = when (e.status) {
                    ScanItemStatus.Matched -> Icons.Rounded.Check to MaterialTheme.colorScheme.primary
                    ScanItemStatus.Ambiguous -> Icons.AutoMirrored.Rounded.Help to MaterialTheme.colorScheme.tertiary
                    ScanItemStatus.NotFound -> Icons.Rounded.QuestionMark to MaterialTheme.colorScheme.onSurfaceVariant
                    ScanItemStatus.Error -> Icons.Rounded.Error to MaterialTheme.colorScheme.error
                }
                // 手机：每一条结果拼成一张玻璃面板
                LibGroupItem(i, events.size) {
                    FocusListRow(
                        title = e.title,
                        subtitle = e.detail,
                        leading = { if (tv) Icon(icon, null, tint = tint) else ListIcon(icon, content = tint) },
                        trailing = {
                            e.sources.forEach { SourceTag(it) }
                            if (e.unmatchedId != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        },
                        onClick = { e.unmatchedId?.let { nav.open(LibraryMatchRoute(it)) } },
                    )
                }
            }
            if (s != null && s.events.isEmpty() && running) item { EmptyHint("认出来的影片会一条一条出现在这里。") }
        }
    }
}

@Composable
private fun Counter(n: Int, label: String, color: Color) {
    Column {
        // 手机（设计稿「刮削进度」）：数字放大成 28 sp 粗体
        Text(
            n.toString(),
            style = if (LocalIsTv.current) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
            color = color,
        )
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ============================================================================================ 写回 NAS

/** S21「把信息写到 NAS 上？」：列出会新建哪些文件；别人写的 NFO 不碰。 */
@Composable
fun LibraryNfoScreen(container: AppContainer, nav: Navigator, route: LibraryNfoRoute) {
    val repo = container.media.library
    val scope = rememberCoroutineScope()
    val plan by produceState<Result<NfoPlan>?>(null, route.rootId) { value = runCatching { repo.nfoPlan(route.rootId) } }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var done by remember { mutableStateOf<Int?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val tv = LocalIsTv.current
    LibraryPage("写到 NAS 上", nav::back) { padding ->
        val gutter = horizontalGutter()
        val p = plan
        if (p == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@LibraryPage
        }
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 12.dp))) {
            item {
                // 手机（设计稿 S21「写回 NAS 之前」）：整段放进一张 28 dp 圆角的玻璃卡片
                Column(
                    Modifier.widthIn(max = 680.dp).then(if (tv) Modifier else Modifier.fillMaxWidth()).phoneGlass(RoundedCornerShape(28.dp)).padding(phoneDp(20.dp)),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Description, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("把信息写到 NAS 上？", style = MaterialTheme.typography.titleLarge)
                    val plan0 = p.getOrNull()
                    if (plan0 == null) {
                        Text(p.exceptionOrNull()?.message ?: "读不到影视库", color = MaterialTheme.colorScheme.error)
                        return@Column
                    }
                    Text("会在视频旁边新建这些文件，视频本身不动：", style = MaterialTheme.typography.bodyMedium)
                    plan0.movieExample.forEach { name -> FileLine(name) }
                    if (plan0.showExample.isNotEmpty()) {
                        Text("剧集文件夹里：", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                        plan0.showExample.forEach { name -> FileLine(name) }
                    }
                    Surface(
                        color = if (tv) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .42f),
                        shape = RoundedCornerShape(if (tv) 12.dp else 18.dp),
                    ) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.VerifiedUser, null, tint = if (plan0.unwritable == null) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                listOfNotNull(
                                    plan0.foreignNfo.takeIf { it > 0 }?.let { "已有 $it 个 .nfo 不是 myBox 写的，只读不改。" },
                                    plan0.unwritable?.let { "不能写：$it" } ?: "已测试过写入权限。",
                                ).joinToString(""),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                    progress?.let { (d, t) ->
                        LinearProgressIndicator(progress = { if (t > 0) d.toFloat() / t else 0f }, modifier = Modifier.fillMaxWidth())
                        Text("正在写 $d / $t", style = MaterialTheme.typography.bodySmall)
                    }
                    done?.let { Text("写好了 $it 部。以后刮削到新影片也会一起写。", color = MaterialTheme.colorScheme.primary) }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        TextButton(onClick = nav::back) { Text(if (done != null) "完成" else "先不写") }
                        if (done == null) {
                            Button(
                                onClick = {
                                    progress = 0 to plan0.itemCount
                                    scope.launch {
                                        runCatching { repo.writeNfo(route.rootId) { d, t -> progress = d to t } }
                                            .onSuccess { done = it }
                                            .onFailure { error = it.message ?: "写入失败" }
                                        progress = null
                                    }
                                },
                                enabled = plan0.unwritable == null && plan0.itemCount > 0 && progress == null,
                            ) { Text("写入 ${plan0.itemCount} 部") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileLine(name: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(if (name.endsWith(".nfo")) Icons.Rounded.Description else if (name.endsWith("/")) Icons.Rounded.Folder else Icons.Rounded.Image, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(name, style = MaterialTheme.typography.bodyMedium)
    }
}

// ============================================================================================ 刮削设置

/** 刮削设置：TMDB 密钥（用户自己填）、语言、接口地址；后台刮削；忽略词；记住的规则；各个影视库。 */
@Composable
fun LibrarySettingsScreen(container: AppContainer, nav: Navigator) {
    val settings = container.media.settings
    val repo = container.media.library
    val scope = rememberCoroutineScope()
    val prefs by settings.prefs.collectAsState(initial = null)
    val rules by repo.rules.collectAsState(initial = emptyList())
    val roots by repo.roots.collectAsState(initial = emptyList())
    val drives by container.media.drives.drives.collectAsState(initial = emptyList())
    var key by remember { mutableStateOf<String?>(null) }
    var token by remember { mutableStateOf("") }
    var language by remember { mutableStateOf("") }
    var apiBase by remember { mutableStateOf("") }
    var imageBase by remember { mutableStateOf("") }
    var ignore by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var saved by remember { mutableStateOf(false) }
    // S21 多数据源：豆瓣 / Bangumi 开关与来源顺序
    var doubanOn by remember { mutableStateOf(true) }
    var bangumiOn by remember { mutableStateOf(true) }
    var priority by remember { mutableStateOf<List<String>?>(null) }
    val sourceLabels = mapOf("nfo" to "NFO", "tmdb" to "TMDB", "douban" to "豆瓣", "bangumi" to "Bangumi")

    fun saveSources(list: List<String> = priority ?: listOf("nfo", "tmdb", "douban", "bangumi")) {
        priority = list
        scope.launch { settings.setScrapeSources(doubanOn, bangumiOn, list.joinToString(",")) }
    }

    LaunchedEffect(prefs != null) {
        val p = prefs ?: return@LaunchedEffect
        if (key == null) {
            val (k, t) = settings.tmdbSecrets(p)
            key = k
            token = t
            language = p.tmdbLanguage
            apiBase = p.tmdbApiBase
            imageBase = p.tmdbImageBase
            ignore = p.ignoreWords
            doubanOn = p.scrapeDouban
            bangumiOn = p.scrapeBangumi
            priority = p.scrapePriority.split(',').map(String::trim).filter { it in sourceLabels }
                .ifEmpty { listOf("nfo", "tmdb", "douban", "bangumi") }
        }
    }

    fun config() = TmdbConfig(apiKey = key.orEmpty().trim(), bearerToken = token.trim(), language = language.ifBlank { "zh-CN" }, apiBaseUrl = apiBase.ifBlank { TmdbConfig.DEFAULT_API_BASE }, imageBaseUrl = imageBase.ifBlank { TmdbConfig.DEFAULT_IMAGE_BASE })

    LibraryPage("刮削设置", nav::back) { padding ->
        val p: MediaPrefs = prefs ?: run {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@LibraryPage
        }
        val gutter = horizontalGutter()
        // 手机（设计稿 S21「刮削设置」）：开关和来源顺序拼成玻璃面板，说明文字对齐 24 dp 页边距
        val textInset = Modifier.padding(horizontal = phoneDp(8.dp))
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp))) {
            item {
                Column(Modifier.widthIn(max = 680.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("TMDB")
                    Text(
                        "填了 TMDB 的 API Key（v3）或读访问令牌（v4）后，刮削会补全海报、简介、演职员和评分，待确认页也能联网搜候选。不填时只按文件名和已有的 NFO 认。密钥加密保存在这台设备上。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = textInset,
                    )
                    val mask = if (show) VisualTransformation.None else PasswordVisualTransformation()
                    LibTextField(key.orEmpty(), { key = it; result = null; saved = false }, singleLine = true, label = { Text("API Key（v3）") }, visualTransformation = mask, modifier = Modifier.fillMaxWidth(),
                        trailingIcon = { IconButton(onClick = { show = !show }) { Icon(if (show) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (show) "隐藏" else "显示") } })
                    LibTextField(token, { token = it; result = null; saved = false }, singleLine = true, label = { Text("读访问令牌（v4，可不填）") }, visualTransformation = mask, modifier = Modifier.fillMaxWidth())
                    LibTextField(language, { language = it; saved = false }, singleLine = true, label = { Text("语言") }, placeholder = { Text("zh-CN") }, supportingText = { Text("缺了的字段用英文补") }, modifier = Modifier.fillMaxWidth())
                    LibTextField(apiBase, { apiBase = it; result = null; saved = false }, singleLine = true, label = { Text("接口地址") }, placeholder = { Text(TmdbConfig.DEFAULT_API_BASE) }, supportingText = { Text("国内直连常常不通时，可以换成自己的反向代理") }, modifier = Modifier.fillMaxWidth())
                    LibTextField(imageBase, { imageBase = it; saved = false }, singleLine = true, label = { Text("图片地址") }, placeholder = { Text(TmdbConfig.DEFAULT_IMAGE_BASE) }, modifier = Modifier.fillMaxWidth())
                    result?.let { (ok, text) -> Text(text, color = if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = textInset) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = {
                                testing = true
                                result = null
                                scope.launch {
                                    val cfg = config()
                                    val route = container.appNetwork.routeFor(cfg.apiBaseUrl)
                                    // 测试不重试：连不上时要尽快告诉用户，而不是等三四轮超时
                                    result = runCatching { TmdbClient(cfg.copy(maxRetries = 0), container.okHttp).testConnection() }
                                        .fold(
                                            { true to "连接成功（$route）" },
                                            { e ->
                                                val host = runCatching { java.net.URI(cfg.apiBaseUrl).host }.getOrNull() ?: "TMDB"
                                                val timedOut = e is MediaException && e.kind == MediaErrorKind.Timeout
                                                false to if (timedOut) {
                                                    "连接 $host 超时：这个错误发生在 TCP 层，Key 还没被验证。" +
                                                        if (route == "直连") {
                                                            "这台设备现在直连连不上 TMDB（国内网络常常如此），可以在「接口地址」填自己的反向代理，或到 设置 › 网络 配一个能用的代理再测。"
                                                        } else {
                                                            "当前线路是「$route」，先到 设置 › 网络 改成直连或换一个能用的代理再测。"
                                                        }
                                                } else {
                                                    (e.message ?: "连接失败") + "（$route）"
                                                }
                                            },
                                        )
                                    testing = false
                                }
                            },
                            enabled = !testing && config().hasCredentials,
                        ) {
                            if (testing) LoadingIndicator(Modifier.size(20.dp)) else Icon(Icons.Rounded.NetworkCheck, null)
                            Spacer(Modifier.width(6.dp))
                            Text("测试")
                        }
                        Button(onClick = {
                            scope.launch {
                                settings.setTmdb(key.orEmpty(), token, language, apiBase, imageBase)
                                saved = true
                            }
                        }) { Text(if (saved) "已保存" else "保存") }
                    }

                    SectionTitle("数据源")
                    Text(
                        "多数据源准入：豆瓣查电影和剧集，Bangumi 只查动画。TMDB 每秒最多 20 次，豆瓣每 3 秒最多一次，Bangumi 每秒一次；" +
                            "被 429 / 403 限流时只暂停这一个源，其它照常。查不到就空着，不影响已认出的结果。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = textInset,
                    )
                    GroupPanel {
                        SwitchRow("豆瓣", "没有公开接口，尽力而为；最近被限流过时只暂停豆瓣", doubanOn) {
                            doubanOn = it
                            scope.launch { settings.setScrapeSources(it, bangumiOn, (priority ?: listOf("nfo", "tmdb", "douban", "bangumi")).joinToString(",")) }
                        }
                        LibDivider(20.dp)
                        SwitchRow("Bangumi", "只查动画（由类型里的「动画」或 Bangumi 的动画分类识别）", bangumiOn) {
                            bangumiOn = it
                            scope.launch { settings.setScrapeSources(doubanOn, it, (priority ?: listOf("nfo", "tmdb", "douban", "bangumi")).joinToString(",")) }
                        }
                    }
                    if (priority != null) {
                        Text("每样信息先信谁（上下移动调整顺序；评分两个都显示）", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp).then(textInset))
                        GroupPanel {
                        priority!!.forEachIndexed { i, id ->
                            if (i > 0) LibDivider()
                            FocusListRow(
                                title = sourceLabels[id] ?: id,
                                subtitle = when (id) {
                                    "nfo" -> "已有的 NFO 永远第一个读"
                                    "tmdb" -> "海报、简介、演职员"
                                    "douban" -> "中文简介、豆瓣评分"
                                    "bangumi" -> "动画评分与集数"
                                    else -> null
                                },
                                leading = { Text("${i + 1}", style = MaterialTheme.typography.titleMedium) },
                                trailing = {
                                    IconButton(enabled = i > 0, onClick = {
                                        val list = priority!!.toMutableList()
                                        val v = list.removeAt(i)
                                        list.add(i - 1, v)
                                        saveSources(list)
                                    }) { Icon(Icons.Rounded.KeyboardArrowUp, "上移") }
                                    IconButton(enabled = i < priority!!.lastIndex, onClick = {
                                        val list = priority!!.toMutableList()
                                        val v = list.removeAt(i)
                                        list.add(i + 1, v)
                                        saveSources(list)
                                    }) { Icon(Icons.Rounded.KeyboardArrowDown, "下移") }
                                },
                                onClick = {},
                            )
                        }
                        }
                    }

                    SectionTitle("后台刮削")
                    GroupPanel {
                        SwitchRow("每天检查新文件", "打开位置时也会检查（离上次超过 30 分钟）", p.periodicScan) { scope.launch { settings.setPeriodicScan(it, p.periodicScanRequiresCharging) } }
                        LibDivider(20.dp)
                        SwitchRow("手机上只在连着 Wi-Fi 并且在充电时", "电视没有这个限制", p.periodicScanRequiresCharging, enabled = p.periodicScan) { scope.launch { settings.setPeriodicScan(p.periodicScan, it) } }
                    }

                    SectionTitle("文件名规则")
                    LibTextField(
                        ignore, { ignore = it }, label = { Text("忽略词") }, placeholder = { Text("sample, 花絮, trailer") },
                        supportingText = { Text("文件名或文件夹名里有这些词的不参加刮削，逗号分开。样片、预告、花絮默认就会跳过。") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (ignore != p.ignoreWords) TextButton(onClick = { scope.launch { settings.setIgnoreWords(ignore.trim()) } }) { Text("保存忽略词") }
                }
            }
            item { SectionTitle(if (rules.isEmpty()) "记住的规则：还没有" else "记住的规则 ${rules.size} 条") }
            itemsIndexed(rules, key = { _, r -> "rule" + r.keyword }) { i, r ->
                LibGroupItem(i, rules.size, dividerStart = 18.dp) {
                    FocusListRow(
                        title = "「${r.keyword}」",
                        subtitle = "认成 ${r.title}${r.year?.let { "（$it）" } ?: ""}，${if (r.type == "tv") "剧集" else "电影"}，TMDB ${r.tmdbId}",
                        onClick = {},
                        trailing = { IconButton(onClick = { scope.launch { repo.deleteRule(r.keyword) } }) { Icon(Icons.Rounded.Delete, "删除规则") } },
                    )
                }
            }
            item { SectionTitle("影视库") }
            if (roots.isEmpty()) item { EmptyHint("还没有影视库。在文件夹视图的菜单里选「整理成影视库」。") }
            itemsIndexed(roots, key = { _, r -> "root" + r.id }) { i, r ->
                val d = drives.firstOrNull { it.id == r.driveId }
                LibGroupItem(i, roots.size) {
                    FocusListRow(
                        title = r.name,
                        subtitle = listOfNotNull("${d?.name ?: "已删除的位置"} ${r.path}", r.lastScanSummary?.let { "$it，${Fmt.relative(r.lastScanAt)}" }, if (r.writeNfo) "写回 NAS" else null).joinToString("；"),
                        leading = { ListIcon(Icons.Rounded.Folder) },
                        trailing = {
                            TextButton(onClick = { nav.open(LibraryNfoRoute(r.id)) }) { Text("写 NFO") }
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        },
                        onClick = { nav.open(LibrarySetupRoute(r.driveId, r.path)) },
                    )
                }
            }
            item { Spacer(Modifier.size(32.dp)) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    // 手机：放在玻璃面板里，左右 20 dp、行高 60 dp 起
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(horizontal = phoneDp(20.dp), vertical = if (LocalIsTv.current) 4.dp else 12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange, enabled = enabled)
    }
}
