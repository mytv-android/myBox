package com.mytv.box.ui.detail

import com.mytv.box.share.DeepLinks
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ExternalPlayer
import com.mytv.box.data.db.VodCollect
import com.mytv.box.data.db.VodRecord
import com.mytv.box.tvbox.PlayLine
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.SearchQueryRoute
import com.mytv.box.ui.navigation.VodPlayerRoute
import com.mytv.box.ui.cast.CastPanelContent
import com.mytv.box.ui.components.GlassIconButton
import com.mytv.box.ui.theme.AmbientBackdrop
import com.mytv.box.ui.theme.AmbientShade
import com.mytv.box.ui.theme.GlassLevel
import com.mytv.box.ui.theme.LocalIsTv
import com.mytv.box.ui.theme.LocalOnAmbient
import com.mytv.box.ui.theme.glassColor
import com.mytv.box.ui.theme.LocalReduceMotion
import com.mytv.box.ui.vod.ChangeSourceSheet
import com.mytv.box.ui.vod.DetailSkeleton
import com.mytv.box.ui.vod.EmptyState
import com.mytv.box.ui.vod.SiteAvatar
import com.mytv.box.ui.vod.Tone
import com.mytv.box.ui.vod.VodCard
import com.mytv.box.ui.vod.WidthClass
import com.mytv.box.ui.vod.formatClock
import com.mytv.box.ui.vod.latencyText
import com.mytv.box.ui.vod.remarksLabel
import com.mytv.box.ui.vod.scoreOf
import com.mytv.box.ui.vod.tvFocus
import com.mytv.box.ui.vod.vodPosterSharedElement
import com.mytv.box.ui.vod.widthClass
import com.mytv.box.playback.PlaybackInfo
import com.mytv.box.vod.TitleMatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** 详情页（设计稿 S08）。 */
@Composable
fun DetailScreen(container: AppContainer, route: DetailRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val vm: DetailViewModel = viewModel(key = "detail:${route.siteKey}:${route.vodId}") { DetailViewModel(container, route) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val record by vm.record.collectAsState(null)
    val collect by vm.collect.collectAsState(null)
    val grid by vm.grid.collectAsState(true)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var change by rememberSaveable { mutableStateOf(false) }
    var download by rememberSaveable { mutableStateOf(false) }
    var cast by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.events.collect { snackbar.showSnackbar(it) } }
    // 从播放页返回时静默合并一次（播放层通过 DetailContentInbox 回传 playerContent 时立即生效）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.refreshFromCache()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val actions = DetailActions(
        play = { line, index, start -> open(VodPlayerRoute(route.siteKey, route.vodId, ui.detail?.vodName ?: route.name, ui.detail?.vodPic ?: route.pic, line.flag, index, start)) },
        resume = { r -> open(VodPlayerRoute(r.sourceKey, r.vodId, r.vodName, r.vodPic, r.flag, r.episodeIndex)) },
        favorite = vm::toggleFavorite,
        follow = vm::toggleFollow,
        selectLine = vm::selectLine,
        change = { change = true },
        download = { download = true },
        cast = { cast = true },
        share = {
            val d = ui.detail
            val name = d?.vodName ?: route.name
            val text = "《$name》" + listOfNotNull(d?.vodYear, d?.typeName).joinToString(" · ", prefix = " ") + "\n来自 myBox · ${ui.siteName}" +
                "\n在 myBox 里打开：" + DeepLinks.detail(route.siteKey, route.vodId, name, d?.vodPic ?: route.pic)
            runCatching { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "分享")) }
        },
        refresh = { vm.load(refresh = true) },
        person = { open(SearchQueryRoute(it)) },
        openItem = { item -> open(DetailRoute(route.siteKey, item.vodId, item.vodName, item.vodPic)) },
        back = back,
    )

    val tv = LocalIsTv.current
    val wide = widthClass() == WidthClass.Expanded
    Box(Modifier.fillMaxSize()) {
        val d = ui.detail
        if (tv) {
            // 电视保持原来的不透明版式（设计稿 S08 电视）
            when {
                d != null -> TvDetailContent(d, ui, record, collect, grid, vm, actions)
                ui.loading -> Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                    DetailSkeleton()
                }
                else -> Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                    IconButton(onClick = back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
                    DetailErrorState(ui, vm, onChange = { change = true })
                }
            }
        } else {
            // v0.7（设计稿 2.2）：整页铺在这部片封面的氛围底上；加载中也先画大图与片名，海报共享元素从第一帧就有落点
            CompositionLocalProvider(LocalOnAmbient provides true) {
                when {
                    d == null && !ui.loading -> Box(Modifier.fillMaxSize()) {
                        AmbientBackdrop(route.pic, Modifier.fillMaxSize(), AmbientShade.Deep)
                        Column(Modifier.fillMaxSize()) {
                            Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = back, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
                            DetailErrorState(ui, vm, onChange = { change = true })
                        }
                    }
                    wide -> WideDetail(d, ui, route, record, collect, grid, vm, actions)
                    else -> PhoneDetail(d, ui, route, record, collect, grid, vm, actions)
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (change) {
        val d = ui.detail
        ChangeSourceSheet(
            container, name = d?.vodName ?: route.name, year = TitleMatcher.yearOf(d?.vodYear),
            siteKey = route.siteKey, vodId = route.vodId, current = d, record = record,
            onPlay = { cand ->
                change = false
                val rec = record
                val ep = rec?.episodeIndex ?: 0
                val idx = if (cand.episodes > 0) ep.coerceAtMost(cand.episodes - 1) else ep
                val flag = cand.detail?.lines?.firstOrNull()?.flag ?: ""
                open(VodPlayerRoute(cand.site.key, cand.item.vodId, cand.item.vodName, cand.item.vodPic ?: d?.vodPic, flag, idx, rec?.positionMs?.takeIf { idx == ep && it > 0 }))
            },
            onDetail = { cand -> change = false; open(DetailRoute(cand.site.key, cand.item.vodId, cand.item.vodName, cand.item.vodPic)) },
            onDismiss = { change = false },
        )
    }
    if (download) {
        val line = ui.detail?.lines?.getOrNull(ui.line)
        if (line != null) DownloadDialog(line, vm.freeSpace(), onDismiss = { download = false }) { indices -> download = false; vm.download(indices) }
        else download = false
    }
    if (cast) {
        val d = ui.detail
        val line = d?.lines?.getOrNull(ui.line)
        if (d != null && line != null) {
            // 详情页还没有解析播放地址：myBox / TVBox 会整部片交过去自己解析；DLNA 需要播放页里的地址。
            val ep = if (line.episodes.isEmpty()) 0 else
                (record?.takeIf { it.flag == line.flag }?.episodeIndex?.coerceIn(0, line.episodes.lastIndex) ?: 0)
            val info = PlaybackInfo(
                title = d.vodName,
                episodeName = line.episodes.getOrNull(ep)?.name,
                siteName = ui.siteName,
                pic = d.vodPic ?: route.pic,
                positionMs = record?.takeIf { it.flag == line.flag }?.positionMs ?: 0,
                siteKey = route.siteKey,
                vodId = route.vodId,
                flag = line.flag,
                episodeIndex = ep,
                episodeCount = line.episodes.size,
                ready = true,
            )
            val playback = remember(info) { MutableStateFlow(info) }
            // 投屏面板（设计稿 S17 `.sheet.b7-sheet`）：手机上是 32 dp 圆角的厚玻璃，电视保持默认实心
            ModalBottomSheet(
                onDismissRequest = { cast = false },
                shape = if (tv) BottomSheetDefaults.ExpandedShape else RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
                containerColor = if (tv) BottomSheetDefaults.ContainerColor else glassColor(GlassLevel.Thick),
                contentColor = MaterialTheme.colorScheme.onSurface,
                scrimColor = if (tv) BottomSheetDefaults.ScrimColor else Color.Black.copy(alpha = .36f),
            ) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                    CastPanelContent(
                        container, playback,
                        onCasted = { message, next ->
                            cast = false
                            scope.launch { snackbar.showSnackbar(message) }
                            next?.let(open)
                        },
                        onExternal = { _: ExternalPlayer? ->
                            cast = false
                            scope.launch { snackbar.showSnackbar("用其它播放器打开请在播放页操作（需要先解析出地址）") }
                        },
                    )
                }
            }
        } else cast = false
    }
}

/** 加载失败（设计稿 S20）：电视与手机共用，手机上外面再垫一层氛围底。 */
@Composable
private fun DetailErrorState(ui: DetailUiState, vm: DetailViewModel, onChange: () -> Unit) {
    EmptyState(
        Icons.Rounded.CloudOff, "详情没加载出来", ui.error, tone = Tone.Error, shape = MaterialShapes.Cookie6Sided,
        primary = if (ui.siteExists) "重试" to { vm.load(refresh = true) } else null,
        secondary = "试试其他站点" to onChange,
    )
}

internal class DetailActions(
    val play: (PlayLine, Int, Long?) -> Unit,
    val resume: (VodRecord) -> Unit,
    val favorite: () -> Unit,
    val follow: () -> Unit,
    val selectLine: (Int) -> Unit,
    val change: () -> Unit,
    val download: () -> Unit,
    val cast: () -> Unit,
    val share: () -> Unit,
    val refresh: () -> Unit,
    val person: (String) -> Unit,
    val openItem: (com.mytv.box.tvbox.VodItem) -> Unit,
    val back: () -> Unit,
)

private val HTML_TAG = Regex("<[^>]+>")

/** vod_content 先去 HTML 标签与常见实体。 */
fun cleanContent(text: String?): String =
    text.orEmpty().replace(HTML_TAG, "").replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace(Regex("[\\s　]+"), " ").trim()

/** 导演、演员：按逗号、斜杠、顿号、空格拆分。 */
fun splitPeople(text: String?): List<String> =
    text.orEmpty().split(Regex("[,，/、|;；\\s]+")).map { it.trim() }.filter { it.isNotEmpty() && it.length <= 20 }.distinct()

/**
 * 电视详情（设计稿 S08 电视）：左信息右选集，不透明，进入时焦点落在「继续」。
 * 手机、平板与折叠屏的 v0.7 版式在 DetailGlass.kt。
 */
@Composable
private fun TvDetailContent(d: VodDetail, ui: DetailUiState, record: VodRecord?, collect: VodCollect?, grid: Boolean, vm: DetailViewModel, a: DetailActions) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
    val line = d.lines.getOrNull(ui.line)
    // 卡片与封面的 sharedElement 在 NavDisplay 层完成；这里补背景淡入和详情晚到时的封面局部过渡
    val appear = rememberDetailAppear(d.vodId)
    Box(Modifier.fillMaxSize()) {
        Backdrop(d.vodPic, Modifier.fillMaxSize(), alpha = .35f, appear = appear)
        Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp)) {
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(bottom = 32.dp)) {
                item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
                item { TopActions(a, stuck = false, title = null, onResume = null) }
                item { Identity(d, ui, collect, appear) }
                item { PlayRow(d, line, record, collect, a, playFocus) }
                item { Description(d, ui) }
                item { People(d, a.person) }
                item { Alternatives(ui, a.change) }
                if (ui.recommend.isNotEmpty()) item { RecommendShelf(ui.recommendTitle, ui.recommend, a.openItem) }
            }
            Spacer(Modifier.width(24.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .92f),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.width(520.dp).fillMaxHeight().padding(vertical = 16.dp),
            ) {
                LazyColumn(contentPadding = PaddingValues(16.dp)) {
                    episodesSection(d, ui, line, record, grid, vm, a, true)
                }
            }
        }
    }
}

/**
 * 详情入场进度（S08「海报飞到身份区，背景大图同时淡入」）。
 *
 * 海报的跨页面飞行由 MyBoxApp 的 SharedTransitionLayout + NavDisplay 完成；详情数据晚到、
 * 或共享元素没有匹配上时，用这里的封面缩放淡入和背景淡入兜底。减少动效时直接落到终态。
 */
@Composable
internal fun rememberDetailAppear(key: Any?): () -> Float {
    val reduceMotion = LocalReduceMotion.current
    val anim = remember(key, reduceMotion) { Animatable(if (reduceMotion) 1f else 0f) }
    LaunchedEffect(key, reduceMotion) {
        if (reduceMotion) {
            anim.snapTo(1f)
        } else {
            anim.snapTo(0f)
            anim.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 380f))
        }
    }
    return { anim.value }
}

@Composable
private fun Backdrop(pic: String?, modifier: Modifier, alpha: Float, appear: (() -> Float)? = null) {
    val surface = MaterialTheme.colorScheme.surface
    Box(
        modifier.graphicsLayer {
            val p = appear?.invoke() ?: 1f
            this.alpha = p
            val s = 1.04f - 0.04f * p
            scaleX = s
            scaleY = s
        },
    ) {
        if (!pic.isNullOrBlank()) AsyncImage(pic, null, contentScale = ContentScale.Crop, alpha = alpha, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to surface.copy(alpha = .25f), 0.55f to surface.copy(alpha = .6f), 1f to surface)))
    }
}

@Composable
private fun TopActions(a: DetailActions, stuck: Boolean, title: String?, onResume: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = a.back, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
        if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        else Spacer(Modifier.weight(1f))
        if (stuck && onResume != null) {
            FilledTonalButton(onClick = onResume) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Text("继续") }
        } else {
            IconButton(onClick = a.share, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.Share, "分享") }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.tvFocus(CircleShape)) { Icon(Icons.Rounded.MoreVert, "更多") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("刷新详情") }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) }, onClick = { menu = false; a.refresh() })
                    DropdownMenuItem(text = { Text("换源") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) }, onClick = { menu = false; a.change() })
                    DropdownMenuItem(text = { Text("追更") }, leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null) }, onClick = { menu = false; a.follow() })
                }
            }
        }
    }
}

/** 身份区：海报、片名、年份 / 地区 / 类型、评分与更新角标、来自哪个站点。 */
@Composable
private fun Identity(d: VodDetail, ui: DetailUiState, collect: VodCollect?, appear: () -> Float = { 1f }) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.width(112.dp).aspectRatio(2f / 3f)
                .vodPosterSharedElement(d.vodId)
                .graphicsLayer {
                    val p = appear()
                    val s = 0.86f + 0.14f * p
                    scaleX = s
                    scaleY = s
                    alpha = p
                    translationY = -18.dp.toPx() * (1f - p)
                }
                .clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (!d.vodPic.isNullOrBlank()) AsyncImage(d.vodPic, d.vodName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Icon(Icons.Rounded.Movie, null, tint = c.onSurfaceVariant)
        }
        Spacer(Modifier.width(16.dp))
        Column(
            Modifier.weight(1f).graphicsLayer {
                val p = appear()
                alpha = 0.35f + 0.65f * p
            },
        ) {
            Text(
                d.vodName, style = if (d.vodName.length > 10) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val meta = listOfNotNull(d.vodYear?.takeIf(String::isNotBlank), d.vodArea?.takeIf(String::isNotBlank), d.typeName?.takeIf(String::isNotBlank)).joinToString(" · ")
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                scoreOf(d.vodRemarks)?.let { Text(it, color = Color(0xFFE5A100), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall) }
                // 评分已单独显示，角标只留「更新至 N 集 / HD」这类文字（设计稿 S08）
                remarksLabel(d.vodRemarks)?.let {
                    Surface(color = c.secondaryContainer, shape = RoundedCornerShape(6.dp)) {
                        Text(it.take(16), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Text(ui.siteName, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1)
                if (collect?.follow == true) Icon(Icons.Rounded.NotificationsActive, "追更中", Modifier.size(16.dp), tint = c.primary)
            }
        }
    }
}

/** 分体播放按钮 + 收藏、换源、缓存、投屏（追更放在溢出菜单）。 */
@Composable
private fun PlayRow(d: VodDetail, line: PlayLine?, record: VodRecord?, collect: VodCollect?, a: DetailActions, focus: FocusRequester) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
        Box {
            SplitButtonLayout(
                leadingButton = {
                    SplitButtonDefaults.LeadingButton(
                        onClick = {
                            if (record != null) a.resume(record) else line?.let { a.play(it, 0, null) }
                        },
                        enabled = line != null || record != null,
                        modifier = Modifier.focusRequester(focus).tvFocus(RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                        Spacer(Modifier.width(8.dp))
                        Text(playLabel(record, line, " "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                trailingButton = {
                    SplitButtonDefaults.TrailingButton(checked = menu, onCheckedChange = { menu = it }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                        Icon(Icons.Rounded.ExpandMore, "更多播放方式", Modifier.size(SplitButtonDefaults.TrailingIconSize))
                    }
                },
            )
            PlayMenu(menu, onDismiss = { menu = false }, d, line, record, a)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryAction(if (collect != null) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd, if (collect != null) "已收藏" else "收藏", collect != null, a.favorite, Modifier.weight(1f))
            SecondaryAction(Icons.Rounded.SwapHoriz, "换源", false, a.change, Modifier.weight(1f))
            SecondaryAction(Icons.Rounded.Download, "缓存", false, a.download, Modifier.weight(1f))
            SecondaryAction(Icons.Rounded.Cast, "投屏", false, a.cast, Modifier.weight(1f))
        }
    }
}

/** 分体按钮的文案：有记录时「继续 第 7 集 18:42」，没有时「播放 第 1 集」；[sep] 是集名与进度之间的分隔。 */
internal fun playLabel(record: VodRecord?, line: PlayLine?, sep: String): String =
    if (record != null) {
        "继续 " + record.episodeName.ifBlank { "第 ${record.episodeIndex + 1} 集" } + if (record.positionMs > 0) sep + formatClock(record.positionMs) else ""
    } else {
        "播放 " + (line?.episodes?.firstOrNull()?.name ?: "第 1 集")
    }

/**
 * 分体按钮右侧展开的菜单（设计稿 S08 标注 2）：从头播放这一集、播放下一集、选择线路、从第 1 集播放。
 * 「选择线路」的对话框挂在这里，菜单收起后仍能弹出。
 */
@Composable
internal fun PlayMenu(expanded: Boolean, onDismiss: () -> Unit, d: VodDetail, line: PlayLine?, record: VodRecord?, a: DetailActions) {
    var linePicker by remember { mutableStateOf(false) }
    DropdownMenu(expanded, onDismissRequest = onDismiss) {
        val l = line
        if (record != null) {
            val recLine = d.lines.firstOrNull { it.flag == record.flag } ?: l
            if (recLine != null) {
                DropdownMenuItem(text = { Text("从头播放这一集") }, onClick = { onDismiss(); a.play(recLine, record.episodeIndex, 0) })
                if (record.episodeIndex + 1 < recLine.episodes.size) {
                    DropdownMenuItem(text = { Text("播放下一集") }, onClick = { onDismiss(); a.play(recLine, record.episodeIndex + 1, 0) })
                }
            }
        }
        if (d.lines.size > 1) {
            DropdownMenuItem(text = { Text("选择线路") }, leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null) }, onClick = { onDismiss(); linePicker = true })
        }
        if (l != null) DropdownMenuItem(text = { Text("从第 1 集播放（${l.flag}）") }, onClick = { onDismiss(); a.play(l, 0, 0) })
    }
    if (linePicker) {
        LinePickerDialog(d, line?.flag, onDismiss = { linePicker = false }) { i, picked ->
            linePicker = false
            a.selectLine(i)
            val index = if (picked.episodes.isEmpty()) 0 else
                (record?.episodeIndex?.coerceIn(0, picked.episodes.lastIndex) ?: 0)
            val start = record?.takeIf { it.flag == picked.flag }?.positionMs
            a.play(picked, index, start)
        }
    }
}

/** 「选择线路」：从分体菜单展开，选中后直接在这一条线路上从当前进度起播。 */
@Composable
private fun LinePickerDialog(d: VodDetail, currentFlag: String?, onDismiss: () -> Unit, onPick: (Int, PlayLine) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择线路") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                d.lines.forEachIndexed { i, l ->
                    Surface(
                        onClick = { onPick(i, l) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (l.flag == currentFlag) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).tvFocus(RoundedCornerShape(12.dp)),
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(l.flag == currentFlag, onClick = { onPick(i, l) })
                            Column(Modifier.weight(1f)) {
                                Text(l.flag.ifBlank { "线路 ${i + 1}" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${l.episodes.size} 集", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SecondaryAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    Surface(
        onClick = onClick, shape = shape,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.tvFocus(shape),
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** 线路、正倒序、分段与选集网格。 */
private fun LazyListScope.episodesSection(
    d: VodDetail,
    ui: DetailUiState,
    line: PlayLine?,
    record: VodRecord?,
    grid: Boolean,
    vm: DetailViewModel,
    a: DetailActions,
    tv: Boolean,
) {
    if (d.lines.isEmpty() || line == null) {
        item {
            Text("站点没有给出播放列表。可以试试换源。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        }
        return
    }
    item {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            itemsIndexed(d.lines) { i, l ->
                FilterChip(
                    selected = i == ui.line, onClick = { vm.selectLine(i) },
                    label = { Text("${l.flag}（${l.episodes.size}）", maxLines = 1) },
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                )
            }
        }
    }
    item {
        val watchedTo = record?.takeIf { it.flag == line.flag }?.episodeIndex
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${line.episodes.size} 集" + (watchedTo?.let { "，已看到第 ${it + 1} 集" } ?: ""),
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = vm::toggleReverse, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                Icon(Icons.Rounded.SwapVert, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(if (ui.reverse) "倒序" else "正序")
            }
            IconButton(onClick = { vm.setGrid(!grid) }, modifier = Modifier.tvFocus(CircleShape)) {
                Icon(if (grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, if (grid) "列表" else "网格")
            }
        }
    }
    item {
        EpisodeGrid(line, ui.reverse, grid, record?.takeIf { it.flag == line.flag }, serial = isSerial(d), tv = tv) { index -> a.play(line, index, null) }
    }
}

internal fun isSerial(d: VodDetail): Boolean {
    val r = d.vodRemarks.orEmpty()
    return r.contains("更新") || r.contains("连载") || r.contains("更至")
}

/**
 * 选集网格：已看的降低对比加下划线，正在看的变成胶囊；超过 50 集（电视 10 集）分段。
 * [v7] 是 v0.7 的玻璃选集面板（设计稿 S08 `.app.v7 .ep`）：格子 50 dp 高、16 dp 圆角、半透明底，
 * 正在看的一集是主色实心胶囊，间距 10 dp；面板自己留边距，这里不再加。电视传 false，保持原样。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeGrid(line: PlayLine, reverse: Boolean, grid: Boolean, record: VodRecord?, serial: Boolean, tv: Boolean, v7: Boolean = false, onPlay: (Int) -> Unit) {
    val segmentSize = if (tv) 10 else 50
    val total = line.episodes.size
    val segments = (total + segmentSize - 1) / segmentSize
    val currentSegment = record?.episodeIndex?.div(segmentSize) ?: 0
    var segment by remember(line.flag, reverse) { mutableIntStateOf(if (reverse) (segments - 1 - currentSegment).coerceAtLeast(0) else currentSegment) }
    val indices = (0 until total).toList().let { if (reverse) it.reversed() else it }
    val shown = if (segments > 1) indices.drop(segment * segmentSize).take(segmentSize) else indices
    val short = line.episodes.all { it.name.length <= 4 }
    val c = MaterialTheme.colorScheme
    val current = remember { FocusRequester() }
    LaunchedEffect(tv, line.flag) { if (tv && record != null) runCatching { current.requestFocus() } }
    val gap = if (v7) 10.dp else 8.dp
    val cellHeight = if (v7) 50.dp else 44.dp
    Column(Modifier.padding(horizontal = if (v7) 0.dp else 16.dp)) {
        if (segments > 1) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(if (v7) 8.dp else 6.dp), contentPadding = PaddingValues(top = 6.dp, bottom = if (v7) 12.dp else 6.dp)) {
                items(segments) { s ->
                    val part = indices.drop(s * segmentSize).take(segmentSize)
                    if (v7) {
                        // 玻璃胶囊（设计稿 `.chip.gl`）：选中是 secondaryContainer 实心
                        FilterChip(
                            selected = s == segment, onClick = { segment = s },
                            label = { Text("${part.first() + 1}–${part.last() + 1}", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp)) },
                            shape = RoundedCornerShape(50),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = c.surfaceContainerHighest.copy(alpha = .42f),
                                labelColor = c.onSurface,
                                selectedContainerColor = c.secondaryContainer,
                                selectedLabelColor = c.onSecondaryContainer,
                            ),
                            modifier = Modifier.height(34.dp).tvFocus(RoundedCornerShape(50)),
                        )
                    } else {
                        FilterChip(
                            selected = s == segment, onClick = { segment = s },
                            label = { Text("${part.first() + 1}–${part.last() + 1}") },
                            modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                        )
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cell = if (grid && short) 58.dp else if (grid) 150.dp else maxWidth
            val columns = (maxWidth / (cell + gap)).toInt().coerceAtLeast(1)
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                val cells: List<Int?> = shown + if (serial && (!reverse && segment == segments - 1 || reverse && segment == 0)) listOf(null) else emptyList()
                cells.chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { i ->
                            if (i == null) {
                                Box(Modifier.weight(1f).height(cellHeight), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Schedule, "还在连载", tint = c.outline)
                                }
                                return@forEach
                            }
                            val ep = line.episodes[i]
                            val isCurrent = record?.episodeIndex == i
                            val watched = record != null && i < record.episodeIndex
                            val shape = if (isCurrent) RoundedCornerShape(50) else RoundedCornerShape(if (v7) 16.dp else 12.dp)
                            val color = when {
                                isCurrent && v7 -> c.primary
                                isCurrent -> c.primaryContainer
                                v7 -> c.surfaceContainerHighest.copy(alpha = .55f)
                                else -> c.surfaceContainerHigh
                            }
                            Surface(
                                onClick = { onPlay(i) },
                                shape = shape,
                                color = color,
                                contentColor = when {
                                    !v7 -> contentColorFor(color)
                                    isCurrent -> c.onPrimary
                                    else -> c.onSurface
                                },
                                modifier = Modifier.weight(1f).height(cellHeight)
                                    .then(if (isCurrent) Modifier.focusRequester(current) else Modifier)
                                    .tvFocus(shape)
                                    .alpha(if (watched) .55f else 1f),
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
                                    Text(
                                        ep.name.ifBlank { "第 ${i + 1} 集" },
                                        style = if (v7) MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp) else MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = when {
                                            isCurrent -> FontWeight.Bold
                                            v7 -> FontWeight.Medium
                                            else -> FontWeight.Normal
                                        },
                                        textDecoration = if (watched) TextDecoration.Underline else null,
                                    )
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (tv) {
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                com.mytv.box.ui.home.KeyHint("OK", "播放这一集")
                com.mytv.box.ui.home.KeyHint("▲", "线路与分段")
                com.mytv.box.ui.home.KeyHint("长按 OK", "从头播放")
                com.mytv.box.ui.home.KeyHint("菜单", "换源")
            }
        }
    }
}

/** 简介：默认站点 vod_content（先去 HTML 标签），可切到豆瓣简介；豆瓣对不上时只留站点简介。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Description(d: VodDetail, ui: DetailUiState) {
    val site = cleanContent(d.vodContent)
    val douban = ui.doubanIntro
    if (site.isEmpty() && douban == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showDouban by rememberSaveable { mutableStateOf(false) }
    // 豆瓣简介晚到或没匹配上时退回站点简介；站点没有简介时直接用豆瓣的
    val fromDouban = douban != null && (showDouban || site.isEmpty())
    val text = if (fromDouban) douban.orEmpty() else site.ifEmpty { douban.orEmpty() }
    if (text.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("简介", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起" else "展开") }
        }
        if (douban != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (site.isNotEmpty()) {
                    FilterChip(
                        selected = !fromDouban, onClick = { showDouban = false },
                        label = { Text("站点简介") }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                    )
                }
                FilterChip(
                    selected = fromDouban, onClick = { showDouban = true },
                    label = { Text("豆瓣简介") }, modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)),
                )
                Text(
                    if (fromDouban) "来源 豆瓣条目" else "来源 vod_content",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            d.vodDirector?.takeIf(String::isNotBlank)?.let { InfoLine("导演", it) }
            val kind = listOfNotNull(d.typeName, d.vodArea, d.vodYear).filter(String::isNotBlank).joinToString(" / ")
            if (kind.isNotEmpty()) InfoLine("类型 / 地区 / 年份", kind)
            if (douban == null) {
                Text("来源：站点 vod_content", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

/** 演职员：来自 vod_director 与 vod_actor；站点不给头像，用人名首字配固定形状。点人名去搜索。 */
@Composable
private fun People(d: VodDetail, onPerson: (String) -> Unit) {
    val directors = splitPeople(d.vodDirector).map { it to "导演" }
    val actors = splitPeople(d.vodActor).filter { a -> directors.none { it.first == a } }.map { it to "主演" }
    val people = (directors + actors).take(20)
    if (people.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        Text("演职员", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(people) { (name, role) ->
                Surface(onClick = { onPerson(name) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.tvFocus(RoundedCornerShape(16.dp))) {
                    Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SiteAvatar(name, name, 32.dp)
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(role, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** 「另有 N 个站点有这部」：最快的那个写在副标题里。 */
@Composable
private fun Alternatives(ui: DetailUiState, onClick: () -> Unit) {
    if (ui.alternatives <= 0) return
    val f = ui.fastest
    Surface(
        onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(16.dp).tvFocus(RoundedCornerShape(20.dp), 1.02f),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.TravelExplore, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("另有 ${ui.alternatives} 个站点有这部", style = MaterialTheme.typography.titleSmall)
                if (f != null) Text(
                    "${f.site.name}最快，${latencyText(f.latencyMs, false)}" +
                        if (f.episodes > 0) "，同为 ${f.episodes} 集" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
}

/** 同类推荐（设计稿 S08）：本站同分类的在播内容，横向海报架。 */
@Composable
private fun RecommendShelf(title: String, items: List<com.mytv.box.tvbox.VodItem>, onItem: (com.mytv.box.tvbox.VodItem) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(items, key = { it.vodId }) { item ->
                VodCard(item, onClick = { onItem(item) }, modifier = Modifier.width(112.dp))
            }
        }
    }
}

/** 选几集缓存到本机（设计稿 S08「缓存」）：显示剩余空间；Android 13 起先要通知权限（下载进度在通知里）。 */
@Composable
private fun DownloadDialog(line: PlayLine, freeBytes: Long, onDismiss: () -> Unit, onConfirm: (List<Int>) -> Unit) {
    val context = LocalContext.current
    var selected by remember(line.flag) { mutableStateOf(emptySet<Int>()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onConfirm(selected.toList()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("缓存到本机") },
        text = {
            Column {
                Text(
                    "线路「${line.flag}」，剩余空间 " + if (freeBytes > 0) "%.1f GB".format(freeBytes / 1_073_741_824.0) else "未知",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(selected.size == line.episodes.size, { all -> selected = if (all) line.episodes.indices.toSet() else emptySet() })
                    Text("全选（${line.episodes.size} 集）")
                }
                LazyColumn(Modifier.height(320.dp)) {
                    itemsIndexed(line.episodes) { i, ep ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(i in selected, { on -> selected = if (on) selected + i else selected - i })
                            Text(ep.name.ifBlank { "第 ${i + 1} 集" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = selected.isNotEmpty(), onClick = {
                val need = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                if (need) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else onConfirm(selected.toList())
            }) { Text("下载 ${selected.size} 集") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

