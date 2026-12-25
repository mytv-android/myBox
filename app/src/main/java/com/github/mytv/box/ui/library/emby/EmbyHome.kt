package com.github.mytv.box.ui.library.emby

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.library.emby.EmbyAccount
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.emby.EmbyClient
import com.github.mytv.box.media.emby.EmbyImageType
import com.github.mytv.box.media.emby.EmbyItem
import com.github.mytv.box.media.emby.EmbyItemTypes
import com.github.mytv.box.media.emby.ServerKind
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.library.EmbyAddServerRoute
import com.github.mytv.box.ui.library.EmbyItemRoute
import com.github.mytv.box.ui.library.EmbyLibraryRoute
import com.github.mytv.box.ui.library.EmbyLiveRoute
import com.github.mytv.box.ui.library.EmbySearchRoute
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusBox
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.LibPanel
import com.github.mytv.box.ui.library.common.Note
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.library.common.tvOr
import com.github.mytv.box.ui.library.common.LetterAvatar
import com.github.mytv.box.ui.library.common.MediaPosterCard
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** 服务器首页的数据（S15 平板 / 手机媒体库首页四行）。 */
data class EmbyHomeData(
    val views: List<EmbyItem> = emptyList(),
    val counts: Map<String, Int> = emptyMap(),
    val resume: List<EmbyItem> = emptyList(),
    val nextUp: List<EmbyItem> = emptyList(),
    val latest: List<Pair<EmbyItem, List<EmbyItem>>> = emptyList(),
)

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val message: String, val kind: MediaErrorKind = MediaErrorKind.Other) : Load<Nothing>

    companion object {
        fun failed(e: Throwable) = Failed(e.message ?: "加载失败", (e as? MediaException)?.kind ?: MediaErrorKind.Other)
    }
}

class EmbyHomeModel(private val container: AppContainer) : ViewModel() {
    private val repo = container.media.emby
    private val _state = MutableStateFlow<Load<EmbyHomeData>>(Load.Loading)
    val state: StateFlow<Load<EmbyHomeData>> = _state.asStateFlow()
    private var accountId: String? = null

    init {
        viewModelScope.launch {
            repo.current.filterNotNull().distinctUntilChangedBy { it.id }.collect {
                accountId = it.id
                refresh()
            }
        }
        viewModelScope.launch {
            container.media.embyReporter.changed.collect { if (it == accountId) refresh(silent = true) }
        }
    }

    fun refresh(silent: Boolean = false) {
        val id = accountId ?: return
        viewModelScope.launch {
            if (!silent) _state.value = Load.Loading
            _state.value = try {
                val client = repo.client(id)
                Load.Ready(loadHome(client)).also { repo.markOk(id) }
            } catch (e: Exception) {
                repo.markError(id, e)
                if (silent && _state.value is Load.Ready) return@launch
                Load.failed(e)
            }
        }
    }

    private suspend fun loadHome(client: EmbyClient): EmbyHomeData = coroutineScope {
        val views = async { client.userViews() }
        val resume = async { runCatching { client.resume(limit = 16) }.getOrDefault(emptyList()) }
        val nextUp = async { runCatching { client.nextUp(limit = 16) }.getOrDefault(emptyList()) }
        val v = views.await()
        val latestViews = v.filter { it.collectionType in setOf("movies", "tvshows", null, "homevideos", "mixed", "musicvideos") }.take(6)
        val latest = latestViews.map { view -> async { view to runCatching { client.latest(parentId = view.id, limit = 16) }.getOrDefault(emptyList()) } }
        val counts = v.map { view ->
            async {
                // ChildCount 是直接子项（常常是文件夹数），电影 / 剧集按类型数才对得上「N 部」
                val typed = runCatching {
                    when (view.collectionType) {
                        "movies" -> client.count(view.id, listOf(EmbyItemTypes.MOVIE))
                        "tvshows" -> client.count(view.id, listOf(EmbyItemTypes.SERIES))
                        else -> null
                    }
                }.getOrNull()
                val count = typed ?: view.recursiveItemCount ?: view.childCount
                view.id to count
            }
        }
        EmbyHomeData(
            views = v,
            counts = counts.awaitAll().mapNotNull { (k, c) -> c?.let { k to it } }.toMap(),
            resume = resume.await(),
            nextUp = nextUp.await(),
            latest = latest.awaitAll().filter { it.second.isNotEmpty() },
        )
    }
}

/**
 * 媒体库页「媒体服务器」分段：服务器胶囊 + 首页各行。[bottomPadding] 是浮动底栏让出的高度；
 * [onAmbient] 报告「继续观看」第一项的背景图，手机上拿来做整页的氛围底。
 */
@Composable
fun EmbyHomeSection(container: AppContainer, nav: Navigator, bottomPadding: Dp = 0.dp, onAmbient: (String?) -> Unit = {}) {
    val accounts by container.media.emby.accounts.collectAsState(initial = null)
    val current by container.media.emby.current.collectAsState(initial = null)
    val list = accounts
    if (list == null) {
        Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) { LoadingIndicator() }
        return
    }
    val account = current
    val tv = LocalIsTv.current
    if (account == null || list.isEmpty()) LaunchedEffect(Unit) { onAmbient(null) }
    if (list.isEmpty()) {
        MessageBox(
            Icons.Rounded.Dns,
            "还没有添加媒体服务器",
            "家里的 Emby、Jellyfin 加进来以后，按服务器的媒体库浏览，播放进度回写服务器，换一台设备接着看。",
            modifier = Modifier.padding(bottom = bottomPadding),
            primary = "添加服务器" to { nav.open(EmbyAddServerRoute) },
        )
        return
    }
    if (account == null) {
        // S15：这些账号登录时没勾「保持登录」，本次启动不自动进入；点一下即可用已保存的令牌继续
        val scope = rememberCoroutineScope()
        if (!tv) {
            // 手机（设计稿 v0.7）：说明压在氛围底上，账号列成一张玻璃面板
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding + Space.Section),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("选择要进入的服务器", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp))
                Note("这些账号没有勾「保持登录」，重新打开应用后需要再点一次。令牌还保存在这台设备上。", Modifier.padding(horizontal = 8.dp))
                LibPanel(Modifier.padding(top = 6.dp)) {
                    list.forEachIndexed { i, a ->
                        if (i > 0) PanelDivider()
                        FocusListRow(
                            title = a.server.name,
                            subtitle = a.userName,
                            leading = { ServerBadge(a.server.kind, size = 40) },
                            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                            onClick = { scope.launch { container.media.emby.select(a.id) } },
                        )
                    }
                }
                TextButton(onClick = { nav.open(EmbyAddServerRoute) }) { Text("添加服务器") }
            }
            return
        }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("选择要进入的服务器", style = MaterialTheme.typography.titleLarge)
            Text(
                "这些账号没有勾「保持登录」，重新打开应用后需要再点一次。令牌还保存在这台设备上。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            list.forEach { a ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    FilledTonalButton(
                        onClick = { scope.launch { container.media.emby.select(a.id) } },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text("${a.server.name} · ${a.userName}")
                    }
                }
            }
            TextButton(onClick = { nav.open(EmbyAddServerRoute) }) { Text("添加服务器") }
        }
        return
    }
    val model: EmbyHomeModel = viewModel { EmbyHomeModel(container) }
    val state by model.state.collectAsState()
    val client by androidx.compose.runtime.produceState<EmbyClient?>(null, account.id) { value = runCatching { container.media.emby.client(account.id) }.getOrNull() }
    val scope = rememberCoroutineScope()
    var confirmLogout by remember { mutableStateOf(false) }
    val gutter = horizontalGutter()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            ServerCapsule(
                account = account,
                accounts = list,
                onSelect = { scope.launch { container.media.emby.select(it.id) } },
                onAdd = { nav.open(EmbyAddServerRoute) },
                onLogout = { confirmLogout = true },
                modifier = Modifier.weight(1f),
            )
            if (!tv) Spacer(Modifier.width(4.dp))
            PageAction(Icons.Rounded.Search, "搜索", onClick = { nav.open(EmbySearchRoute(account.id)) })
            val ready = state as? Load.Ready
            if (ready?.value?.views?.any { it.collectionType == "livetv" } == true) {
                PageAction(Icons.Rounded.LiveTv, "电视直播", onClick = { nav.open(EmbyLiveRoute(account.id)) })
            }
            PageAction(Icons.Rounded.Refresh, "刷新", onClick = { model.refresh() })
        }
        when (val s = state) {
            Load.Loading -> Box(Modifier.fillMaxSize().padding(bottom = bottomPadding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            is Load.Failed -> MessageBox(
                Icons.Rounded.Dns,
                if (s.kind == MediaErrorKind.Unauthorized) "登录已失效" else "连不上 ${account.server.name}",
                s.message,
                modifier = Modifier.padding(bottom = bottomPadding),
                primary = if (s.kind == MediaErrorKind.Unauthorized) "重新登录" to { nav.open(loginRoute(account)) } else "重试" to { model.refresh() },
                secondary = "添加其他服务器" to { nav.open(EmbyAddServerRoute) },
            )
            is Load.Ready -> client?.let { c -> EmbyHomeRows(s.value, account, c, nav, bottomPadding, onAmbient) }
        }
    }
    if (confirmLogout) {
        GlassAlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出「${account.userName}」？") },
            text = { Text("会从 ${account.server.name} 注销这台设备，并删除保存的登录信息。服务器上的观看记录不受影响。") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; scope.launch { container.media.emby.remove(account.id) } }) { Text("退出") } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
        )
    }
}

fun loginRoute(account: EmbyAccount) = com.github.mytv.box.ui.library.EmbyLoginRoute(
    account.server.baseUrl, account.server.id, account.server.name, account.server.kind.name, account.server.version, account.server.localAddress,
)

/** 服务器胶囊（S15）：和源胶囊同一个样子，点开在服务器和账号之间切换；Jellyfin 与 Emby 用不同颜色。 */
@Composable
fun ServerCapsule(
    account: EmbyAccount,
    accounts: List<EmbyAccount>,
    onSelect: (EmbyAccount) -> Unit,
    onAdd: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FocusBox(onClick = { open = true }, shape = RoundedCornerShape(28.dp)) {
            // 手机：玻璃胶囊（设计稿 `.source-pill.glass`）；电视保持实心
            Surface(color = tvOr(MaterialTheme.colorScheme.surfaceContainerHigh), shape = RoundedCornerShape(28.dp), modifier = Modifier.phoneGlass(RoundedCornerShape(28.dp))) {
                Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ServerBadge(account.server.kind)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f, fill = false)) {
                        Text(account.server.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${account.userName}，${account.server.kind.name} ${account.server.version}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.UnfoldMore, null, modifier = Modifier.padding(start = 6.dp).size(20.dp))
                }
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            accounts.forEach { a ->
                DropdownMenuItem(
                    leadingIcon = { ServerBadge(a.server.kind, size = 28) },
                    text = { Text("${a.server.name}  ·  ${a.userName}") },
                    trailingIcon = { if (a.id == account.id) Icon(Icons.Rounded.Check, null) },
                    onClick = { open = false; onSelect(a) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(leadingIcon = { Icon(Icons.Rounded.Add, null) }, text = { Text("添加服务器或账号") }, onClick = { open = false; onAdd() })
            DropdownMenuItem(leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) }, text = { Text("退出这个账号") }, onClick = { open = false; onLogout() })
        }
    }
}

@Composable
fun ServerBadge(kind: ServerKind, size: Int = 36) {
    val (text, color) = when (kind) {
        ServerKind.Jellyfin -> "JF" to Color(0xFF7B4FD6)
        ServerKind.Emby -> "E" to Color(0xFF2E9E4F)
    }
    Box(Modifier.size(size.dp).background(color, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, style = if (size >= 36) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun EmbyHomeRows(data: EmbyHomeData, account: EmbyAccount, client: EmbyClient, nav: Navigator, bottomPadding: Dp, onAmbient: (String?) -> Unit) {
    val tv = LocalIsTv.current
    // 手机上货架左右是页边距 24 dp（设计稿 `.shelf`），电视沿用安全区
    val gutter = if (tv) horizontalGutter() else Space.Page
    // 顶部背景取自「继续观看」第一项；那一项没有背景图就往后找，都没有就不画（不留空白）
    val heroBackdrop = remember(data) {
        (data.resume + data.nextUp).firstNotNullOfOrNull { client.imageFor(it, EmbyImageType.Backdrop, maxWidth = 1280, withToken = true) }
    }
    LaunchedEffect(heroBackdrop) { onAmbient(heroBackdrop) }
    val now = System.currentTimeMillis()
    fun open(item: EmbyItem) = nav.open(EmbyItemRoute(account.id, item.id, item.name))
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp + bottomPadding)) {
        if (!tv) {
            // 手机：背景图已经铺成整页的氛围底（设计稿 S15「顶部大图和主题色取自继续观看第一项」），这里只留分区标题
            item { com.github.mytv.box.ui.components.SectionTitle("媒体库") }
        } else if (heroBackdrop != null) {
            item(key = "hero") {
                Box(Modifier.fillMaxWidth().height(if (tv) 120.dp else 96.dp)) {
                    AsyncImage(heroBackdrop, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = .45f)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))))
                    Text("媒体库", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = gutter, vertical = 8.dp))
                }
            }
        } else {
            item { SectionTitle("媒体库", Modifier.padding(horizontal = gutter)) }
        }
        item(key = "views") {
            LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(data.views, key = { it.id }) { view ->
                    val count = data.counts[view.id]
                    MediaPosterCard(
                        title = view.name,
                        subtitle = count?.let { "$it " + if (view.collectionType == "tvshows" || view.collectionType == "movies") "部" else "个" },
                        image = client.imageFor(view, EmbyImageType.Primary, maxWidth = 480, withToken = true),
                        aspect = 16f / 9f,
                        modifier = Modifier.width(if (tv) 240.dp else 180.dp),
                        onClick = {
                            if (view.collectionType == "livetv") nav.open(EmbyLiveRoute(account.id))
                            else nav.open(EmbyLibraryRoute(account.id, view.id, view.name, view.collectionType))
                        },
                    )
                }
            }
        }
        if (data.resume.isNotEmpty()) {
            item { RowHeader("继续观看", gutter) { nav.open(EmbyLibraryRoute(account.id, null, "继续观看", special = "resume")) } }
            item(key = "resume") {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(data.resume, key = { "r" + it.id }) { item ->
                        val runtime = item.runtimeMillis ?: 0
                        val pos = item.userData?.positionMillis ?: 0
                        MediaPosterCard(
                            title = item.seriesName ?: item.name,
                            subtitle = listOfNotNull(item.episodeLabel, if (runtime > 0) Fmt.remaining(runtime - pos) else null).joinToString(" "),
                            image = client.imageFor(item, EmbyImageType.Thumb, maxWidth = 480, withToken = true) ?: client.imageFor(item, EmbyImageType.Primary, maxWidth = 480, withToken = true),
                            progress = item.playedPercent?.let { (it / 100).toFloat() } ?: if (runtime > 0) pos.toFloat() / runtime else null,
                            aspect = 16f / 9f,
                            modifier = Modifier.width(if (tv) 260.dp else 200.dp),
                            onClick = { open(item) },
                        )
                    }
                }
            }
        }
        if (data.nextUp.isNotEmpty()) {
            item { RowHeader("下一集", gutter) { nav.open(EmbyLibraryRoute(account.id, null, "下一集", special = "nextup")) } }
            item(key = "nextup") {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(data.nextUp, key = { "n" + it.id }) { item ->
                        MediaPosterCard(
                            title = item.seriesName ?: item.name,
                            subtitle = item.runtimeMillis?.let { Fmt.runtime((it / 60_000).toInt()) },
                            topBadge = item.episodeLabel,
                            image = client.imageFor(item, EmbyImageType.Primary, maxWidth = 480, withToken = true) ?: client.imageFor(item, EmbyImageType.Thumb, maxWidth = 480, withToken = true),
                            aspect = 16f / 9f,
                            modifier = Modifier.width(if (tv) 260.dp else 200.dp),
                            onClick = { open(item) },
                        )
                    }
                }
            }
        }
        data.latest.forEach { (view, items) ->
            item { RowHeader("最近添加的${view.name}", gutter) { nav.open(EmbyLibraryRoute(account.id, view.id, view.name, view.collectionType)) } }
            item(key = "latest-" + view.id) {
                LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(items, key = { "l" + view.id + it.id }) { item ->
                        val isNew = item.dateCreated?.let { runCatching { now - Instant.parse(it).toEpochMilli() < 7 * 86_400_000L }.getOrNull() } == true
                        MediaPosterCard(
                            title = item.seriesName?.takeIf { item.type == EmbyItemTypes.EPISODE } ?: item.name,
                            subtitle = item.productionYear?.toString(),
                            topBadge = if (isNew) "新" else null,
                            badge = item.userData?.unplayedItemCount?.takeIf { it > 0 }?.toString(),
                            played = item.isPlayed,
                            image = client.imageFor(item, EmbyImageType.Primary, maxWidth = 360, withToken = true),
                            modifier = Modifier.width(if (tv) 150.dp else 116.dp),
                            onClick = { open(item) },
                        )
                    }
                }
            }
        }
        if (data.views.isEmpty() && data.resume.isEmpty()) {
            item { com.github.mytv.box.ui.library.common.EmptyHint("这个账号看不到任何媒体库。请在服务器后台给它开放媒体库访问权限。") }
        }
    }
}

@Composable
private fun RowHeader(title: String, gutter: androidx.compose.ui.unit.Dp, onAll: () -> Unit) {
    if (!LocalIsTv.current) {
        com.github.mytv.box.ui.components.SectionTitle(title, action = "全部", onAction = onAll)
        return
    }
    SectionTitle(title, Modifier.padding(horizontal = gutter)) {
        TextButton(onClick = onAll) {
            Text("全部")
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        }
    }
}
