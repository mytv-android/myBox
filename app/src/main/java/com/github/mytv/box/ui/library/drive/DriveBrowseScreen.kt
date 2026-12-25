package com.github.mytv.box.ui.library.drive

import androidx.activity.compose.BackHandler
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.library.MediaPrefs
import com.github.mytv.box.library.drive.Drive
import com.github.mytv.box.library.drive.DriveGroup
import com.github.mytv.box.library.drive.DriveType
import com.github.mytv.box.media.MediaEntry
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaFiles
import com.github.mytv.box.media.MediaKind
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.SidecarSubtitle
import com.github.mytv.box.media.alist.AListFileSystem
import com.github.mytv.box.media.scrape.FilenameParser
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassBottomSheet
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibPanel
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.ListIcon
import com.github.mytv.box.ui.library.common.glassChipBorder
import com.github.mytv.box.ui.library.common.glassChipColors
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.library.common.tvOr
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.library.DriveBrowseRoute
import com.github.mytv.box.ui.library.DriveFormRoute
import com.github.mytv.box.ui.library.LibrarySetupRoute
import com.github.mytv.box.ui.library.LibraryWallRoute
import com.github.mytv.box.ui.library.common.CornerBadge
import com.github.mytv.box.ui.library.common.EmptyHint
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusBox
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.ListDetailPanes
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.isTwoPane
import com.github.mytv.box.ui.library.emby.Load
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 一行：目录项 + 配对的字幕（视频）/ 配对到的视频（字幕）。 */
data class BrowseRow(val entry: MediaEntry, val subtitles: List<SidecarSubtitle> = emptyList(), val pairedWith: String? = null) {
    val chineseSubtitle: Boolean get() = subtitles.any { it.isChinese }
}

data class BrowseListing(val rows: List<BrowseRow>, val truncated: Boolean) {
    val all: List<MediaEntry> get() = rows.map { it.entry }
}

class DriveBrowseModel(private val container: AppContainer, val driveId: String, val path: String) : ViewModel() {
    private val repo = container.media.drives
    val drive = MutableStateFlow<Drive?>(null)
    val state = MutableStateFlow<Load<BrowseListing>>(Load.Loading)
    var fs: MediaFileSystem? = null
        private set

    /** 这个位置的播放记录（路径 → 记录）。 */
    val records = container.history.observe().map { list ->
        list.filter { it.sourceKey == Drive.SOURCE_PREFIX + driveId }.associateBy { it.vodId }
    }

    init {
        viewModelScope.launch {
            drive.value = repo.drive(driveId)
            if (path == "/") runCatching { container.media.library.autoScanIfStale(driveId) }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            if (state.value !is Load.Ready) state.value = Load.Loading
            state.value = try {
                val f = repo.fileSystem(driveId).also { fs = it }
                val listing = f.list(path)
                if (drive.value?.group != DriveGroup.Config) runCatching { repo.markOk(driveId) }
                Load.Ready(build(listing.entries, listing.truncated))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (drive.value?.group != DriveGroup.Config) runCatching { repo.markError(driveId, e) }
                Load.failed(e)
            }
        }
    }

    private fun build(entries: List<MediaEntry>, truncated: Boolean): BrowseListing {
        val visible = entries.filter { !it.isHidden }
        val videos = visible.filter { !it.isDirectory && it.kind == MediaKind.Video }
        val subtitlesOf = videos.associate { it.path to MediaFiles.findSubtitles(it, visible) }
        val pairedTo = buildMap { subtitlesOf.forEach { (video, subs) -> subs.forEach { put(it.entry.path, MediaPaths.name(video)) } } }
        return BrowseListing(
            visible.map { e -> BrowseRow(e, subtitlesOf[e.path].orEmpty(), pairedTo[e.path]) },
            truncated,
        )
    }

    /** AList 目录密码（S16「目录密码」）。 */
    fun setPassword(password: String) {
        (fs as? AListFileSystem)?.client?.setPassword(path, password)
        state.value = Load.Loading
        load()
    }

    suspend fun rename(entry: MediaEntry, newName: String) {
        val f = fs ?: return
        f.move(entry.path, MediaPaths.join(MediaPaths.parent(entry.path), newName))
        load()
    }

    suspend fun move(entry: MediaEntry, targetDir: String) {
        val f = fs ?: return
        f.move(entry.path, MediaPaths.join(targetDir, entry.name))
        load()
    }

    suspend fun delete(entry: MediaEntry) {
        val f = fs ?: return
        f.delete(entry.path)
        load()
    }
}

private fun iconOf(e: MediaEntry): ImageVector = when (e.kind) {
    MediaKind.Directory -> Icons.Rounded.Folder
    MediaKind.Video -> Icons.Rounded.Movie
    MediaKind.Audio -> Icons.Rounded.MusicNote
    MediaKind.Subtitle -> Icons.Rounded.Subtitles
    MediaKind.Image -> Icons.Rounded.Image
    MediaKind.Nfo -> Icons.Rounded.Description
    MediaKind.Other -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

/** 面包屑点到上级：栈里有就退回去（一层一层的返回仍然成立），没有就替换当前页。 */
private fun Navigator.toDrivePath(driveId: String, path: String) {
    val index = backStack.indexOfLast { it is DriveBrowseRoute && it.driveId == driveId && it.path == path }
    if (index >= 0) {
        while (backStack.lastIndex > index) backStack.removeAt(backStack.lastIndex)
    } else {
        replace(DriveBrowseRoute(driveId, path))
    }
}

/** 用系统里能处理它的应用打开（图片、NFO、外部播放器）。 */
private fun openExternal(context: Context, url: String, mime: String?): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(url), mime ?: "*/*").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private enum class BrowseSort(val label: String, val key: MediaFiles.SortKey) { Name("名称", MediaFiles.SortKey.Name), Size("大小", MediaFiles.SortKey.Size), Modified("修改时间", MediaFiles.SortKey.Modified) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveBrowseScreen(container: AppContainer, nav: Navigator, route: DriveBrowseRoute) {
    val model: DriveBrowseModel = viewModel(key = "${route.driveId}|${route.path}") { DriveBrowseModel(container, route.driveId, route.path) }
    val drive by model.drive.collectAsState()
    val state by model.state.collectAsState()
    val records by model.records.collectAsState(initial = emptyMap())
    val prefs by container.media.settings.prefs.collectAsState(initial = MediaPrefs())
    val roots by container.media.library.roots.collectAsState(initial = emptyList())
    val allDrives by container.media.drives.drives.collectAsState(initial = emptyList())
    val context = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun toast(text: String) = scope.launch { snackbar.showSnackbar(text) }

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    // 返回只退一层（设计稿 back.html）：先收起目录内搜索，再离开目录
    BackHandler(enabled = searchOpen) {
        searchOpen = false
        query = ""
    }
    var menuOpen by remember { mutableStateOf(false) }
    var switcherOpen by remember { mutableStateOf(false) }
    var selectedPath by rememberSaveable { mutableStateOf<String?>(null) }
    var sheetFor by remember { mutableStateOf<BrowseRow?>(null) }
    var actionsFor by remember { mutableStateOf<BrowseRow?>(null) }
    var renameFor by remember { mutableStateOf<MediaEntry?>(null) }
    var moveFor by remember { mutableStateOf<MediaEntry?>(null) }
    var deleteFor by remember { mutableStateOf<MediaEntry?>(null) }
    var askPassword by remember { mutableStateOf(false) }

    val writable = drive?.group != DriveGroup.Config && model.fs?.supportsWrite == true
    val rootHere = roots.firstOrNull { it.driveId == route.driveId && MediaPaths.isUnder(route.path, it.path) }

    fun play(row: BrowseRow, fromStart: Boolean = false, subtitle: SidecarSubtitle? = null, subtitlesOff: Boolean = false, extraSubtitles: List<SidecarSubtitle> = emptyList()) {
        scope.launch {
            runCatching {
                container.media.drivePlayback.route(
                    route.driveId, row.entry.path, MediaPaths.baseName(row.entry.name),
                    subtitles = (row.subtitles + extraSubtitles).distinctBy { it.entry.path },
                    chosen = subtitle, subtitlesOff = subtitlesOff,
                    startPositionMs = if (fromStart) 0 else null,
                )
            }.onSuccess { nav.open(it) }.onFailure { toast(smbError(it)) }
        }
    }

    fun openWithSystem(e: MediaEntry, mime: String? = MediaFiles.mimeType(e.name)) {
        scope.launch {
            val url = container.media.drives.headerlessUrl(MediaFileRef(route.driveId, e.path))
            if (url == null || !openExternal(context, url, mime)) toast("没有能打开这个文件的应用")
        }
    }

    val ready = (state as? Load.Ready)?.value
    LaunchedEffect(state) {
        val s = state
        if (s is Load.Failed && s.kind == MediaErrorKind.PasswordRequired) askPassword = true
    }

    // 排序、筛选
    val sort = BrowseSort.entries.firstOrNull { it.name == prefs.browseSort } ?: BrowseSort.Name
    val sortedRows = remember(ready, prefs, query) {
        val rows = ready?.rows.orEmpty().filter { query.isBlank() || it.entry.name.contains(query.trim(), ignoreCase = true) }
        val order = MediaFiles.sorted(rows.map { it.entry }, sort.key, prefs.browseAscending, foldersFirst = true).withIndex().associate { it.value.path to it.index }
        rows.sortedBy { order[it.entry.path] ?: Int.MAX_VALUE }
    }
    val shownRows = if (prefs.browseVideosOnly) sortedRows.filter { it.entry.isDirectory || it.entry.kind == MediaKind.Video } else sortedRows
    val hiddenSubs = if (prefs.browseVideosOnly) sortedRows.count { it.entry.kind == MediaKind.Subtitle } else 0
    val hiddenOther = if (prefs.browseVideosOnly) sortedRows.size - shownRows.size - hiddenSubs else 0
    val folders = sortedRows.count { it.entry.isDirectory }
    val selected = shownRows.firstOrNull { it.entry.path == selectedPath }

    // 位置切换胶囊：电视放在小标题栏里；手机是压在氛围底上的玻璃胶囊（设计稿 `.source-pill.glass`）
    val switcher: @Composable () -> Unit = {
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 8.dp)) {
                            FocusBox(onClick = { switcherOpen = true }, shape = RoundedCornerShape(20.dp)) {
                                Row(
                                    Modifier.then(if (tv) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh) else Modifier.glass(RoundedCornerShape(20.dp)))
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(drive?.type?.icon() ?: Icons.Rounded.Folder, null, Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.widthIn(max = 360.dp)) {
                                        Text(drive?.name ?: "…", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val info = listOfNotNull(drive?.info, drive?.summary?.substringBefore('，')).joinToString("，")
                                        if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(Icons.Rounded.UnfoldMore, null, Modifier.size(18.dp))
                                }
                            }
                        }
                        DropdownMenu(switcherOpen, { switcherOpen = false }) {
                            allDrives.forEach { d ->
                                DropdownMenuItem(
                                    text = { Text(d.name) },
                                    leadingIcon = { Icon(d.type.icon(), null) },
                                    trailingIcon = { if (d.id == route.driveId) Icon(Icons.Rounded.Check, null) },
                                    onClick = { switcherOpen = false; if (d.id != route.driveId) nav.replace(DriveBrowseRoute(d.id)) },
                                )
                            }
                        }
                    }
    }
    val barActions: @Composable RowScope.() -> Unit = {
                    PageAction(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, "在这个目录里找", onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" })
                    Box {
                        PageAction(Icons.Rounded.MoreVert, "更多", onClick = { menuOpen = true })
                        DropdownMenu(menuOpen, { menuOpen = false }) {
                            if (rootHere != null) {
                                DropdownMenuItem(text = { Text("查看影视库「${rootHere.name}」") }, leadingIcon = { Icon(Icons.Rounded.AutoAwesomeMosaic, null) }, onClick = { menuOpen = false; nav.open(LibraryWallRoute(rootHere.id, rootHere.name)) })
                            } else if (!isVirtualPath(route.path)) {
                                DropdownMenuItem(text = { Text("整理成影视库") }, leadingIcon = { Icon(Icons.Rounded.AutoAwesomeMosaic, null) }, onClick = { menuOpen = false; nav.open(LibrarySetupRoute(route.driveId, route.path)) })
                            }
                            DropdownMenuItem(text = { Text("刷新") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menuOpen = false; model.load() })
                            if (drive?.type == DriveType.WebDav || drive?.type == DriveType.AList) {
                                if (drive?.group != DriveGroup.Config) DropdownMenuItem(text = { Text("编辑位置") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menuOpen = false; nav.open(DriveFormRoute(drive!!.type.name, route.driveId)) })
                            }
                        }
                    }
    }
    val body: @Composable (PaddingValues) -> Unit = { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Breadcrumbs(drive, route, onClick = { p -> nav.toDrivePath(route.driveId, p) })
            if (searchOpen) {
                LibTextField(
                    query, { query = it }, singleLine = true, placeholder = { Text("在这个目录里找") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalGutter(), vertical = 4.dp),
                )
            }
            SortBar(
                prefs, sort,
                countText = ready?.let { "${it.rows.size} 项" + if (folders > 0) "，$folders 个文件夹" else "" },
                onSort = { s -> scope.launch { container.media.settings.setBrowse(sort = s.name, ascending = if (s == sort) !prefs.browseAscending else true) } },
                onVideosOnly = { scope.launch { container.media.settings.setBrowse(videosOnly = !prefs.browseVideosOnly) } },
                onGrid = { scope.launch { container.media.settings.setBrowse(grid = !prefs.browseGrid) } },
            )
            when (val s = state) {
                Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                is Load.Failed -> {
                    val secondary: Pair<String, () -> Unit>? = when {
                        s.kind == MediaErrorKind.PasswordRequired -> "输入密码" to { askPassword = true }
                        s.kind == MediaErrorKind.Unauthorized && drive?.group == DriveGroup.Network && (drive?.type == DriveType.WebDav || drive?.type == DriveType.AList) ->
                            "修改账号" to { nav.open(DriveFormRoute(drive!!.type.name, route.driveId)) }
                        else -> null
                    }
                    MessageBox(Icons.Rounded.FolderOpen, "打不开这个目录", smbErrorText(s), primary = "重试" to { model.load() }, secondary = secondary)
                }
                is Load.Ready -> ListDetailPanes(
                    showDetail = false,
                    listFraction = .58f,
                    list = {
                        BrowseList(
                            container = container, driveId = route.driveId,
                            rows = shownRows, grid = prefs.browseGrid, records = records, selectedPath = selectedPath,
                            footer = buildList {
                                if (hiddenSubs > 0 || hiddenOther > 0) add("已隐藏 " + listOfNotNull(hiddenSubs.takeIf { it > 0 }?.let { "$it 个字幕文件" }, hiddenOther.takeIf { it > 0 }?.let { "$it 个其他文件" }).joinToString("和"))
                                if (s.value.truncated) add("这个目录太大，只显示前 2000 项。用右上角的搜索找文件。")
                                if (s.value.rows.isEmpty()) add("这个目录是空的")
                            },
                            onFocusRow = { row -> if (tv && row.entry.kind == MediaKind.Video) selectedPath = row.entry.path },
                            onClick = { row, wide ->
                                val e = row.entry
                                when {
                                    e.isDirectory -> nav.open(DriveBrowseRoute(route.driveId, e.path))
                                    e.kind == MediaKind.Video || e.kind == MediaKind.Audio -> when {
                                        tv || !wide -> play(row)
                                        selectedPath == e.path -> play(row)
                                        else -> selectedPath = e.path
                                    }
                                    else -> openWithSystem(e)
                                }
                            },
                            onLongClick = { row, wide ->
                                if (row.entry.kind == MediaKind.Video && !wide) sheetFor = row else actionsFor = row
                            },
                        )
                    },
                    detail = {
                        if (selected != null) {
                            PreviewPane(
                                container, route.driveId, drive, selected, s.value, records[MediaPaths.normalize(selected.entry.path)],
                                onPlay = { fromStart, sub, off, extra -> play(selected, fromStart, sub, off, extra) },
                                onExternal = { openWithSystem(selected.entry, "video/*") },
                            )
                        } else {
                            EmptyHint("选一个视频，在这里选字幕、看进度，接着播放。", Modifier.padding(top = 48.dp))
                        }
                    },
                )
            }
        }
    }
    if (tv) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = nav::back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") } },
                    title = switcher,
                    actions = barActions,
                )
            },
            content = body,
        )
    } else {
        // 手机（设计稿 S16 v0.7）：氛围底上一行玻璃圆钮与位置胶囊，目录内容在下面
        AmbientScaffold(
            title = drive?.name.orEmpty(),
            back = nav::back,
            topBar = {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(start = 12.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = nav::back)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) { switcher() }
                    barActions(this)
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            content = body,
        )
    }

    sheetFor?.let { row ->
        GlassBottomSheet(onDismissRequest = { sheetFor = null }) {
            PreviewPane(
                container, route.driveId, drive, row, ready ?: BrowseListing(emptyList(), false), records[MediaPaths.normalize(row.entry.path)],
                onPlay = { fromStart, sub, off, extra -> sheetFor = null; play(row, fromStart, sub, off, extra) },
                onExternal = { sheetFor = null; openWithSystem(row.entry, "video/*") },
                extraActions = {
                    if (writable) {
                        FileActionRows(
                            onRename = { sheetFor = null; renameFor = row.entry },
                            onMove = { sheetFor = null; moveFor = row.entry },
                            onDelete = { sheetFor = null; deleteFor = row.entry },
                        )
                    }
                },
            )
        }
    }
    actionsFor?.let { row ->
        val e = row.entry
        GlassAlertDialog(
            onDismissRequest = { actionsFor = null },
            title = { Text(e.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    if (e.kind == MediaKind.Video) {
                        FocusListRow("从头播放", onClick = { actionsFor = null; play(row, fromStart = true) }, leading = { Icon(Icons.Rounded.Replay, null) })
                        FocusListRow("用外部播放器打开", onClick = { actionsFor = null; openWithSystem(e, "video/*") }, leading = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) })
                    } else if (!e.isDirectory) {
                        FocusListRow("用其他应用打开", onClick = { actionsFor = null; openWithSystem(e) }, leading = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) })
                    }
                    if (e.isDirectory && e.extra["virtual"] != "1") {
                        FocusListRow("整理成影视库", onClick = { actionsFor = null; nav.open(LibrarySetupRoute(route.driveId, e.path)) }, leading = { Icon(Icons.Rounded.AutoAwesomeMosaic, null) })
                    }
                    if (writable) {
                        FileActionRows(
                            onRename = { actionsFor = null; renameFor = e },
                            onMove = { actionsFor = null; moveFor = e },
                            onDelete = if (!e.isDirectory) ({ actionsFor = null; deleteFor = e }) else null,
                        )
                    }
                    if (!writable && e.isDirectory.not() && drive?.group == DriveGroup.Config) {
                        Text("来自配置的位置只读。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { actionsFor = null }) { Text("关闭") } },
        )
    }
    renameFor?.let { e ->
        var name by remember(e.path) { mutableStateOf(e.name) }
        GlassAlertDialog(
            onDismissRequest = { renameFor = null },
            title = { Text("重命名") },
            text = { LibTextField(name, { name = it }, singleLine = true, label = { Text("新名称") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && name != e.name && !name.contains('/'), onClick = {
                    renameFor = null
                    scope.launch { runCatching { model.rename(e, name.trim()) }.onFailure { toast(it.message ?: "重命名失败") } }
                }) { Text("重命名") }
            },
            dismissButton = { TextButton(onClick = { renameFor = null }) { Text("取消") } },
        )
    }
    moveFor?.let { e ->
        var target by remember(e.path) { mutableStateOf(MediaPaths.parent(e.path)) }
        GlassAlertDialog(
            onDismissRequest = { moveFor = null },
            title = { Text("移动到") },
            text = {
                Column {
                    Text("在同一个位置里移动「${e.name}」。", style = MaterialTheme.typography.bodyMedium)
                    LibTextField(target, { target = it }, singleLine = true, label = { Text("目标文件夹") }, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                TextButton(enabled = target.isNotBlank() && MediaPaths.normalize(target) != MediaPaths.parent(e.path), onClick = {
                    moveFor = null
                    scope.launch { runCatching { model.move(e, MediaPaths.normalize(target)) }.onFailure { toast(it.message ?: "移动失败") } }
                }) { Text("移动") }
            },
            dismissButton = { TextButton(onClick = { moveFor = null }) { Text("取消") } },
        )
    }
    deleteFor?.let { e ->
        GlassAlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("删除「${e.name}」？") },
            text = { Text("文件会从${drive?.name ?: "这个位置"}上删除，不能恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    deleteFor = null
                    scope.launch { runCatching { model.delete(e) }.onFailure { toast(it.message ?: "删除失败") } }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("取消") } },
        )
    }
    if (askPassword) {
        var password by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { askPassword = false },
            icon = { Icon(Icons.Rounded.Lock, null) },
            title = { Text("这个目录需要密码") },
            text = { LibTextField(password, { password = it }, singleLine = true, label = { Text("目录密码") }) },
            confirmButton = { TextButton(enabled = password.isNotEmpty(), onClick = { askPassword = false; model.setPassword(password) }) { Text("打开") } },
            dismissButton = { TextButton(onClick = { askPassword = false }) { Text("取消") } },
        )
    }
}

private fun smbErrorText(f: Load.Failed): String = when (f.kind) {
    MediaErrorKind.Unauthorized -> "用户名或密码错误。" + f.message
    MediaErrorKind.Forbidden -> "没有读取权限：${f.message}"
    MediaErrorKind.NotFound -> "目录不存在：${f.message}"
    MediaErrorKind.Timeout -> "连接超时：设备可能休眠了或不在线"
    MediaErrorKind.Network -> "连不上：${f.message}"
    MediaErrorKind.PasswordRequired -> "这个目录需要密码"
    else -> f.message
}

@Composable
private fun FileActionRows(onRename: () -> Unit, onMove: () -> Unit, onDelete: (() -> Unit)?) {
    FocusListRow("重命名", onClick = onRename, leading = { Icon(Icons.Rounded.Edit, null) })
    FocusListRow("移动到…", onClick = onMove, leading = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) })
    if (onDelete != null) FocusListRow("删除", onClick = onDelete, leading = { Icon(Icons.Rounded.Delete, null) })
}

/**
 * 面包屑：第一级是位置名（AList 用图标省宽度）；当前目录高亮。
 * 路径太长时从左侧折叠：保留第一级和最后两级，中间收进「…」（点开可以跳到隐藏的任一级）。
 */
@Composable
private fun Breadcrumbs(drive: Drive?, route: DriveBrowseRoute, onClick: (String) -> Unit) {
    val segments = MediaPaths.segments(route.path)
    val crumbs = listOf("/" to (drive?.name ?: "根目录")) + segments.mapIndexed { i, s ->
        ("/" + segments.take(i + 1).joinToString("/")) to if (s == "#all") "浏览全部" else s
    }
    val collapsed = crumbs.size > 4 || crumbs.sumOf { it.second.length } > 32
    val hidden = if (collapsed) crumbs.subList(1, (crumbs.size - 2).coerceAtLeast(1)) else emptyList()
    val shown: List<Pair<String, String>> = if (collapsed && hidden.isNotEmpty()) {
        listOf(crumbs.first(), BREADCRUMB_ELLIPSIS to "…") + crumbs.takeLast(2)
    } else {
        crumbs
    }
    val listState = rememberLazyListState()
    LaunchedEffect(shown.size) { listState.scrollToItem((shown.size - 1).coerceAtLeast(0)) }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = horizontalGutter() - 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        itemsIndexed(shown, key = { _, c -> c.first }) { i, (p, label) ->
            val current = i == shown.lastIndex
            val ellipsis = p == BREADCRUMB_ELLIPSIS
            val tv = LocalIsTv.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ellipsis) {
                    EllipsisCrumb(hidden, onClick)
                } else {
                    // 手机（设计稿 `.app.v7 .crumbs`）：34 dp 高的胶囊，非当前级透明，压在氛围底上
                    FocusBox(onClick = { if (!current) onClick(p) }, shape = RoundedCornerShape(if (tv) 8.dp else 17.dp)) {
                        Row(
                            Modifier
                                .background(if (current) MaterialTheme.colorScheme.secondaryContainer else tvOr(MaterialTheme.colorScheme.surface))
                                .padding(horizontal = if (tv) 8.dp else 12.dp, vertical = if (tv) 6.dp else 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (i == 0 && drive != null) {
                                Icon(drive.type.icon(), null, Modifier.size(18.dp))
                                if (drive.type != DriveType.AList) Spacer(Modifier.width(4.dp))
                            }
                            if (!(i == 0 && drive?.type == DriveType.AList && shown.size > 1)) {
                                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (!current) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private const val BREADCRUMB_ELLIPSIS = "…hidden"

/** 手机存储的「浏览全部」是浏览入口，不能当成影视库根目录。 */
private fun isVirtualPath(path: String): Boolean = MediaPaths.segments(path).lastOrNull() == "#all"

/** 折叠的中间层级：点开列出所有被藏起来的目录，选一个直接跳过去。 */
@Composable
private fun EllipsisCrumb(hidden: List<Pair<String, String>>, onClick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FocusBox(onClick = { open = true }, shape = RoundedCornerShape(8.dp)) {
            Row(
                Modifier.background(tvOr(MaterialTheme.colorScheme.surface)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("…", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(open, { open = false }) {
            hidden.forEach { (path, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onClick(path) })
            }
        }
    }
}

@Composable
private fun SortBar(prefs: MediaPrefs, sort: BrowseSort, countText: String?, onSort: (BrowseSort) -> Unit, onVideosOnly: () -> Unit, onGrid: () -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = horizontalGutter()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        // 一直占着第一项：加载完再插进来的话，LazyRow 会锚定原来的第一项，把计数挤到屏幕外
        item(key = "count") { Text(countText.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(BrowseSort.entries.toList(), key = { it.name }) { s ->
            FilterChip(
                selected = s == sort,
                onClick = { onSort(s) },
                label = { Text(if (s == BrowseSort.Name && s == sort) "名称，文件夹在前" else s.label) },
                leadingIcon = if (s == sort) ({ Icon(if (prefs.browseAscending) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward, if (prefs.browseAscending) "升序" else "降序", Modifier.size(18.dp)) }) else null,
                colors = glassChipColors(), border = glassChipBorder(s == sort),
            )
        }
        item {
            FilterChip(
                prefs.browseVideosOnly, onVideosOnly, label = { Text("只看视频") },
                leadingIcon = if (prefs.browseVideosOnly) ({ Icon(Icons.Rounded.Check, null, Modifier.size(18.dp)) }) else null,
                colors = glassChipColors(), border = glassChipBorder(prefs.browseVideosOnly),
            )
        }
        item {
            IconButton(onClick = onGrid) { Icon(if (prefs.browseGrid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (prefs.browseGrid) "列表" else "网格") }
        }
    }
}

/** 行的副标题：大小、进度、字幕配对。 */
private fun describe(row: BrowseRow, record: VodRecord?): String {
    val e = row.entry
    if (e.isDirectory) return "文件夹"
    val parts = mutableListOf<String>()
    if (e.size >= 0) parts += Fmt.size(e.size)
    when {
        record != null && record.finished -> parts += "已看完"
        record != null && record.positionMs > 0 -> parts += "看到 ${Fmt.clock(record.positionMs)}" + if (record.durationMs > 0) " / ${Fmt.clock(record.durationMs)}" else ""
    }
    if (e.kind == MediaKind.Subtitle) parts += if (row.pairedWith != null) "字幕，已和视频配对" else "字幕"
    return parts.joinToString("，")
}

/** 看过的视频用上次播放画面做缩略图；取帧失败、从没播过时退回文件类型图标（S16「预览」）。 */
private val WATCHED_THUMBS = object : LruCache<String, Bitmap>(24) {}

@Composable
private fun rememberWatchedThumb(container: AppContainer, driveId: String, entry: MediaEntry, record: VodRecord?): Bitmap? {
    val key = remember(entry.path, entry.modified, record?.positionMs, record?.durationMs, record?.finished, driveId) {
        "$driveId|${entry.path}|${entry.modified}|${record?.positionMs}|${record?.durationMs}|${record?.finished == true}"
    }
    val frame by produceState<Bitmap?>(WATCHED_THUMBS.get(key), key) {
        if (record == null || entry.kind != MediaKind.Video) {
            value = null
            return@produceState
        }
        WATCHED_THUMBS.get(key)?.let { value = it; return@produceState }
        value = withContext(Dispatchers.IO) {
            runCatching {
                val playable = container.media.drives.playerPlayable(driveId, entry.path)
                val retriever = MediaMetadataRetriever()
                try {
                    if (playable.headers.isEmpty()) retriever.setDataSource(playable.url)
                    else retriever.setDataSource(playable.url, playable.headers)
                    // 上次停下的画面；已看完就取最后一帧附近的画面
                    val targetMs = when {
                        record.finished && record.durationMs > 0 -> (record.durationMs - 1_000).coerceAtLeast(0)
                        record.positionMs > 0 -> record.positionMs
                        record.durationMs > 0 -> record.durationMs
                        else -> 0L
                    }
                    val us = targetMs * 1_000
                    val bitmap = if (Build.VERSION.SDK_INT >= 27) {
                        retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
                    } else {
                        retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                    bitmap?.also { WATCHED_THUMBS.put(key, it) }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
        }
    }
    return frame
}

@Composable
private fun BrowseList(
    container: AppContainer,
    driveId: String,
    rows: List<BrowseRow>,
    grid: Boolean,
    records: Map<String, VodRecord>,
    selectedPath: String?,
    footer: List<String>,
    onFocusRow: (BrowseRow) -> Unit,
    onClick: (BrowseRow, Boolean) -> Unit,
    onLongClick: (BrowseRow, Boolean) -> Unit,
) {
    val gutter = horizontalGutter()
    val tv = LocalIsTv.current
    // 列表这一栏的宽度不代表窗口宽度：双栏时这一栏可能只有 500 dp，按窗口判断
    val wide = isTwoPane()
    Box(Modifier.fillMaxSize()) {
        if (grid) {
            LazyVerticalGrid(
                GridCells.Adaptive(if (tv) 180.dp else 140.dp),
                contentPadding = PaddingValues(gutter),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(rows, key = { it.entry.path }) { row ->
                    val record = records[MediaPaths.normalize(row.entry.path)]
                    val thumb = rememberWatchedThumb(container, driveId, row.entry, record)
                    Column(Modifier.onFocusChanged { if (it.hasFocus) onFocusRow(row) }) {
                        FocusBox(onClick = { onClick(row, wide) }, onLongClick = { onLongClick(row, wide) }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 10f)) {
                            Box(Modifier.fillMaxSize().background(if (row.entry.path == selectedPath) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                                if (thumb != null) {
                                    Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(iconOf(row.entry), null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (row.subtitles.isNotEmpty()) CornerBadge(if (row.chineseSubtitle) "中字" else "字幕 ${row.subtitles.size}", Modifier.align(Alignment.TopEnd))
                                RecordProgress(record, Modifier.align(Alignment.BottomCenter))
                            }
                        }
                        Text(row.entry.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                items(footer.size, span = { GridItemSpan(maxLineSpan) }) { i -> EmptyHint(footer[i]) }
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = gutter - 8.dp, end = gutter - 8.dp, top = 4.dp, bottom = if (tv) 4.dp else Space.Section)) {
                itemsIndexed(rows, key = { _, r -> r.entry.path }) { index, row ->
                    val e = row.entry
                    val record = records[MediaPaths.normalize(e.path)]
                    val thumb = rememberWatchedThumb(container, driveId, e, record)
                    val playable = e.isDirectory || e.kind == MediaKind.Video || e.kind == MediaKind.Audio
                    // 手机（设计稿 S16）：目录里的文件拼成一张玻璃面板
                    LibGroupItem(index, rows.size, Modifier.padding(horizontal = phoneDp(8.dp))) {
                    FocusListRow(
                        title = e.name,
                        subtitle = describe(row, record),
                        selected = e.path == selectedPath,
                        dimmed = !playable,
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) onFocusRow(row) },
                        leading = {
                            Box(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.clip(RoundedCornerShape(14.dp))), contentAlignment = Alignment.Center) {
                                if (thumb != null) {
                                    Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    ListIcon(iconOf(e))
                                }
                                RecordProgress(record, Modifier.align(Alignment.BottomCenter))
                            }
                        },
                        trailing = {
                            if (row.subtitles.isNotEmpty()) TypeTag(if (row.chineseSubtitle && rows.none { it.entry.kind == MediaKind.Subtitle }) "中字" else "字幕 ${row.subtitles.size}")
                            if (e.kind == MediaKind.Subtitle && row.pairedWith != null) Icon(Icons.Rounded.Link, "已配对", Modifier.size(18.dp))
                            if (e.isDirectory) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        },
                        onClick = { onClick(row, wide) },
                        onLongClick = { onLongClick(row, wide) },
                    )
                    }
                }
                items(footer) { EmptyHint(it) }
            }
        }
    }
}

@Composable
private fun RecordProgress(record: VodRecord?, modifier: Modifier) {
    if (record == null || record.durationMs <= 0) return
    val p = if (record.finished) 1f else record.positionMs.toFloat() / record.durationMs
    LinearProgressIndicator(progress = { p.coerceIn(0f, 1f) }, modifier = modifier.fillMaxWidth().height(3.dp), drawStopIndicator = {}, gapSize = 0.dp)
}

/** 预览：上次进度、字幕选择、文件信息、播放（S16 平板右栏 / 手机底部面板）。 */
@Composable
private fun PreviewPane(
    container: AppContainer,
    driveId: String,
    drive: Drive?,
    row: BrowseRow,
    listing: BrowseListing,
    record: VodRecord?,
    onPlay: (fromStart: Boolean, subtitle: SidecarSubtitle?, off: Boolean, extra: List<SidecarSubtitle>) -> Unit,
    onExternal: () -> Unit,
    extraActions: @Composable () -> Unit = {},
) {
    val e = row.entry
    var choice by remember(e.path) { mutableStateOf<SidecarSubtitle?>(MediaFiles.preferredSubtitle(row.subtitles)) }
    var off by remember(e.path) { mutableStateOf(false) }
    var browseAll by remember(e.path) { mutableStateOf(false) }
    var playMenu by remember { mutableStateOf(false) }
    val resume = record?.takeIf { !it.finished && it.positionMs > 0 }?.positionMs
    val allSubs = remember(listing) { listing.all.filter { it.kind == MediaKind.Subtitle }.map { MediaFiles.describeSubtitle(it, "") } }
    val others = remember(listing, e.path) {
        val title = FilenameParser.parse(e.path).title
        listing.all.filter { it.path != e.path && it.kind == MediaKind.Video && FilenameParser.parse(it.path).title == title }
    }
    val frame = rememberWatchedThumb(container, driveId, e, record)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (resume != null) Text("上次停在 ${Fmt.clock(resume)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(if (LocalIsTv.current) 12.dp else 20.dp), modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(vertical = 8.dp)) {
            Box(contentAlignment = Alignment.Center) {
                if (frame != null) {
                    Image(bitmap = frame.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.Movie, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                CornerBadge(MediaPaths.extension(e.name).uppercase(), Modifier.align(Alignment.TopStart))
                RecordProgress(record, Modifier.align(Alignment.BottomCenter))
            }
        }
        Text(e.name, style = MaterialTheme.typography.titleMedium)
        val location = when (drive?.type) {
            DriveType.Smb -> "smb://" + drive.summary.substringBefore('，') + MediaPaths.parent(e.path)
            else -> (drive?.name ?: "") + MediaPaths.parent(e.path)
        }
        Text(listOfNotNull(e.size.takeIf { it >= 0 }?.let(Fmt::size), location).joinToString("  "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onPlay(false, choice, off, if (choice != null && choice !in row.subtitles) listOf(choice!!) else emptyList()) }) {
                Icon(Icons.Rounded.PlayArrow, null)
                Spacer(Modifier.width(6.dp))
                Text(if (resume != null) "从 ${Fmt.clock(resume)} 继续" else "播放")
            }
            Box {
                IconButton(onClick = { playMenu = true }) { Icon(Icons.Rounded.ExpandMore, "更多播放方式") }
                DropdownMenu(playMenu, { playMenu = false }) {
                    DropdownMenuItem(text = { Text("从头播放") }, leadingIcon = { Icon(Icons.Rounded.Replay, null) }, onClick = { playMenu = false; onPlay(true, choice, off, emptyList()) })
                    DropdownMenuItem(text = { Text("用外部播放器打开") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) }, onClick = { playMenu = false; onExternal() })
                }
            }
        }

        SectionTitle("字幕")
        // 手机：字幕选项放进一张玻璃面板
        LibPanel {
        row.subtitles.forEach { s ->
            SubtitleChoice("${s.label}，同名 ${s.suffix.ifEmpty { "" }}.${s.format}", selected = !off && choice == s) { choice = s; off = false }
        }
        if (row.subtitles.isEmpty()) Text("没有找到同名字幕", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = phoneDp(20.dp), vertical = phoneDp(12.dp)))
        val strays = allSubs.filter { a -> row.subtitles.none { it.entry.path == a.entry.path } }
        if (strays.isNotEmpty()) {
            TextButton(onClick = { browseAll = !browseAll }, modifier = Modifier.padding(horizontal = phoneDp(8.dp))) {
                Icon(Icons.Rounded.FolderOpen, null)
                Spacer(Modifier.width(6.dp))
                Text("从当前目录选择（${strays.size}）")
            }
            if (browseAll) strays.forEach { s -> SubtitleChoice(s.entry.name, selected = !off && choice?.entry?.path == s.entry.path) { choice = s; off = false } }
        }
        SubtitleChoice("不加载", selected = off) { off = true }
        }

        SectionTitle("文件信息")
        e.modified?.let { InfoLine("修改时间", Fmt.dateTime(it)) }
        record?.let { r -> InfoLine("上次播放", Fmt.relative(r.updateTime) + if (r.finished) "，已看完" else if (r.positionMs > 0) "，看到 ${Fmt.clock(r.positionMs)}" else "") }
        if (others.isNotEmpty()) InfoLine("其它版本", others.joinToString("；") { o -> FilenameParser.parse(o.path).let { p -> listOfNotNull(p.resolution, p.source).joinToString(".") }.ifEmpty { o.name } + o.size.takeIf { it >= 0 }?.let { "，" + Fmt.size(it) }.orEmpty() })
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        extraActions()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun SubtitleChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    FocusListRow(title = label, onClick = onClick, leading = { RadioButton(selected, null) }, selected = selected)
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}
