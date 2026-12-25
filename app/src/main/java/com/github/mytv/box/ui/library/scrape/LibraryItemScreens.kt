package com.github.mytv.box.ui.library.scrape

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Sd
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton

import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.library.db.LibraryMerge
import com.github.mytv.box.library.db.LockableField
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.library.drive.Drive
import com.github.mytv.box.library.scan.FieldEdit
import com.github.mytv.box.library.scan.LibraryRepository
import com.github.mytv.box.library.scan.PhonePick
import com.github.mytv.box.library.scan.UnmatchedQrRoute
import com.github.mytv.box.library.scan.UnmatchedQrSession
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaKind
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.scrape.FilenameParser
import com.github.mytv.box.media.scrape.LibraryEpisode
import com.github.mytv.box.media.scrape.LibraryFile
import com.github.mytv.box.media.scrape.LibraryIds
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryPerson
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.MatchCandidate
import com.github.mytv.box.media.scrape.MediaGuess
import com.github.mytv.box.media.scrape.MetadataSource
import com.github.mytv.box.media.scrape.TmdbType
import com.github.mytv.box.media.scrape.UnmatchedItem
import com.github.mytv.box.ui.components.BackButton
import com.github.mytv.box.ui.components.GlassAction
import com.github.mytv.box.ui.components.GlassActionRow
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassIconButton
import com.github.mytv.box.ui.components.MessageBox
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.LibraryInfoRoute
import com.github.mytv.box.ui.library.LibraryItemRoute
import com.github.mytv.box.ui.library.LibraryMatchRoute
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.library.common.EmptyHint
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusBox
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.GlassSegmented
import com.github.mytv.box.ui.library.common.HeroImage
import com.github.mytv.box.ui.library.common.LetterAvatar
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.ListIcon
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.LockMark
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.SourceTag
import com.github.mytv.box.ui.library.common.glassAssistChipBorder
import com.github.mytv.box.ui.library.common.glassAssistChipColors
import com.github.mytv.box.ui.library.common.glassChipBorder
import com.github.mytv.box.ui.library.common.glassChipColors
import com.github.mytv.box.ui.library.common.heroTitleStyle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.pageInset
import com.github.mytv.box.ui.library.common.pagePadding
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.library.common.rememberRefImage
import com.github.mytv.box.ui.library.common.tvOr
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.AmbientBackdrop
import com.github.mytv.box.ui.theme.AmbientShade
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.QrCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private fun sourceLabel(s: MetadataSource) = LibraryRepository.sourceLabel(s)

private fun resolutionRank(f: LibraryFile): Int {
    val r = (f.resolution ?: f.versionLabel ?: MediaPaths.name(f.ref.path)).lowercase()
    return when {
        "2160" in r || "4k" in r || "uhd" in r -> 2160
        "1440" in r -> 1440
        "1080" in r -> 1080
        "720" in r -> 720
        "576" in r -> 576
        "480" in r -> 480
        else -> 0
    }
}

private fun recordKey(ref: MediaFileRef) = Drive.SOURCE_PREFIX + ref.sourceId + "|" + MediaPaths.normalize(ref.path)

@Composable
private fun rememberRecords(container: AppContainer): Map<String, VodRecord> {
    val flow = remember(container) {
        container.history.observe().map { list -> list.filter { it.sourceKey.startsWith(Drive.SOURCE_PREFIX) }.associateBy { it.sourceKey + "|" + it.vodId } }
    }
    val map by flow.collectAsState(initial = emptyMap())
    return map
}

private fun openUrl(context: android.content.Context, url: String) = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

/** 外部链接：TMDB、IMDb、TheTVDB。 */
private fun externalLinks(ids: LibraryIds, tv: Boolean): List<Pair<String, String>> = listOfNotNull(
    ids.tmdb?.let { "TMDB" to "https://www.themoviedb.org/${if (tv) "tv" else "movie"}/$it" },
    ids.imdb?.let { "IMDb" to "https://www.imdb.com/title/$it/" },
    ids.tvdb?.let { "TheTVDB" to "https://thetvdb.com/?tab=series&id=$it" },
    ids.douban?.let { "豆瓣" to "https://movie.douban.com/subject/$it/" },
    ids.bangumi?.let { "Bangumi" to "https://bgm.tv/subject/$it" },
)

// ============================================================================================ 详情

@Composable
fun LibraryItemScreen(container: AppContainer, nav: Navigator, route: LibraryItemRoute) {
    LibraryItemDetail(container, nav, route.kind, route.id, embedded = false)
}

/** 影视库条目详情：海报、简介、字段来源、版本、进度；剧集有季和集。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryItemDetail(container: AppContainer, nav: Navigator, kind: String, id: String, embedded: Boolean) {
    val store = container.media.store
    val movieFlow = remember(kind, id) { if (kind == RoomLibraryStore.KIND_MOVIE) store.observeMovie(id) else null }
    val showFlow = remember(kind, id) { if (kind != RoomLibraryStore.KIND_MOVIE) store.observeShow(id) else null }
    val movie by (movieFlow ?: kotlinx.coroutines.flow.flowOf(null)).collectAsState(initial = null)
    val show by (showFlow ?: kotlinx.coroutines.flow.flowOf(null)).collectAsState(initial = null)
    val records = rememberRecords(container)
    val context = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val focus = remember { FocusRequester() }

    val m: LibraryMovie? = movie?.first
    val s: LibraryShow? = show?.first
    val locks = movie?.second ?: show?.second ?: emptySet()
    if (m == null && s == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
        return
    }
    val title = m?.title ?: s!!.title
    val artwork = m?.artwork ?: s!!.artwork
    val poster = rememberRefImage(container, artwork.posterFile, artwork.posterUrl)
    val backdrop = rememberRefImage(container, artwork.backdropFile, artwork.backdropUrl)
    val source = m?.source ?: s!!.source

    fun play(file: LibraryFile, label: String, fromStart: Boolean = false) {
        scope.launch {
            runCatching { container.media.drivePlayback.route(file, label, poster as? String, if (fromStart) 0 else null) }
                .onSuccess { nav.open(it) }
                .onFailure { snackbar.showSnackbar(it.message ?: "无法播放") }
        }
    }

    // ---- 主按钮的目标
    val movieFiles = m?.files.orEmpty().sortedByDescending(::resolutionRank)
    val episodes = s?.seasons.orEmpty().sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }.flatMap { season -> season.episodes.sortedBy { it.episode } }
    data class Target(val file: LibraryFile, val label: String, val record: VodRecord?)
    val target: Target? = if (m != null) {
        val resumed = movieFiles.mapNotNull { f -> records[recordKey(f.ref)]?.let { f to it } }.maxByOrNull { it.second.updateTime }
        when {
            resumed != null && !resumed.second.finished -> Target(resumed.first, title, resumed.second)
            movieFiles.isNotEmpty() -> Target(movieFiles.first(), title, null)
            else -> null
        }
    } else {
        fun fileOf(e: LibraryEpisode) = e.files.maxByOrNull(::resolutionRank)
        fun labelOf(e: LibraryEpisode) = "$title S%02dE%02d".format(e.season, e.episode) + (e.title?.let { " $it" } ?: "")
        val last = episodes.mapNotNull { e -> fileOf(e)?.let { f -> records[recordKey(f.ref)]?.let { r -> Triple(e, f, r) } } }.maxByOrNull { it.third.updateTime }
        when {
            last != null && !last.third.finished -> Target(last.second, labelOf(last.first), last.third)
            last != null -> episodes.getOrNull(episodes.indexOf(last.first) + 1)?.let { e -> fileOf(e)?.let { Target(it, labelOf(e), null) } }
            else -> episodes.firstOrNull()?.let { e -> fileOf(e)?.let { Target(it, labelOf(e), null) } }
        }
    }
    LaunchedEffect(target?.file?.ref?.path) { if (tv && !embedded && target != null) runCatching { focus.requestFocus() } }

    var seasonNo by rememberSaveable(id) { mutableStateOf<Int?>(null) }
    val seasons = s?.seasons.orEmpty().sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }
    val currentSeason = seasons.firstOrNull { it.number == seasonNo }
        ?: target?.let { t -> seasons.firstOrNull { season -> season.episodes.any { e -> e.files.any { it.ref == t.file.ref } } } }
        ?: seasons.firstOrNull()
    // 手机（设计稿 v0.7 详情）：文字对齐 24 dp 页边距，列表面板离屏幕边 16 dp
    val gutter = if (tv) horizontalGutter() else Space.Page
    val titleGutter = gutter - phoneDp(8.dp)
    // 手机独立页：这部的封面铺成氛围底，清晰的大图压在最上面、一直铺到状态栏下
    val immersive = !tv && !embedded

    androidx.compose.material3.Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = if (embedded || immersive) Color.Transparent else MaterialTheme.colorScheme.surface) { pad ->
        Box(Modifier.fillMaxSize()) {
        if (immersive) AmbientBackdrop((backdrop as? String) ?: (poster as? String), Modifier.fillMaxSize(), AmbientShade.Deep)
        if (!tv && backdrop != null) HeroImage(backdrop, Modifier.fillMaxWidth().aspectRatio(16f / 10f))
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (tv && backdrop != null) {
                AsyncImage(backdrop, null, contentScale = ContentScale.Crop, alpha = .35f, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))))
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                if (!embedded) item {
                    if (tv) {
                        BackButton(nav::back)
                    } else {
                        Column {
                            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "返回", onClick = nav::back, modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp))
                            // 让海报压在大图的下缘
                            if (backdrop != null) Spacer(Modifier.height(88.dp))
                        }
                    }
                }
                item(key = "head") {
                    Row(Modifier.padding(horizontal = gutter, vertical = 8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(if (tv) 12.dp else 16.dp),
                            color = tvOr(MaterialTheme.colorScheme.surfaceContainerHigh),
                            modifier = Modifier.width(if (tv) 160.dp else 112.dp).aspectRatio(2f / 3f).phoneGlass(RoundedCornerShape(16.dp)),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Movie, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (poster != null) AsyncImage(poster, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(title, style = if (tv) MaterialTheme.typography.headlineSmall else heroTitleStyle().copy(fontSize = 28.sp, lineHeight = 34.sp), modifier = Modifier.weight(1f, fill = false))
                                if (LockableField.Title in locks) LockMark(Modifier.padding(start = 6.dp))
                            }
                            val meta = listOfNotNull(
                                m?.originalTitle ?: s?.originalTitle,
                                (m?.year ?: s?.year)?.toString(),
                                (m?.genres ?: s?.genres).orEmpty().take(3).joinToString(" / ").ifEmpty { null },
                                m?.runtimeMinutes?.let(Fmt::runtime),
                                s?.let { "${it.seasons.count { se -> se.number > 0 }.coerceAtLeast(1)} 季，${it.episodeCount} 集" },
                            )
                            Text(meta.joinToString("，"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                                // S21：豆瓣与 TMDB 评分并排显示，不取平均
                                RatingBadge("TMDB", m?.rating ?: s?.rating)
                                RatingBadge("豆瓣", m?.doubanRating ?: s?.doubanRating)
                                RatingBadge("Bangumi", m?.bangumiRating ?: s?.bangumiRating)
                                val quality = if (m != null) LibraryMerge.qualityBadge(m.files) else null
                                quality?.let { SourceTag(it) }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                                // S21：每个字段写出实际来源（多源合并后不再是整条一个来源）
                                val fs = (m?.fieldSources ?: s?.fieldSources).orEmpty()
                                FieldSource("片名", fs["title"] ?: sourceLabel(source), LockableField.Title in locks)
                                if ((m?.plot ?: s?.plot) != null) FieldSource("简介", fs["plot"] ?: sourceLabel(source), LockableField.Plot in locks)
                                if (artwork.hasPoster) FieldSource("海报", fs["poster"] ?: if (artwork.posterFile != null) "NAS" else "TMDB", LockableField.Poster in locks)
                            }
                        }
                    }
                }
                item(key = "actions") {
                    if (!tv) {
                        // 手机：主按钮占满一行，次要动作排成一行玻璃按钮（设计稿 `.gbtn-row`）
                        val resume = target?.record?.takeIf { !it.finished && it.positionMs > 0 }?.positionMs
                        Column(Modifier.padding(horizontal = gutter)) {
                            Button(
                                onClick = { target?.let { play(it.file, it.label) } }, enabled = target != null,
                                modifier = Modifier.padding(top = 10.dp).fillMaxWidth().height(56.dp).focusRequester(focus),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    when {
                                        target == null -> "没有可播放的文件"
                                        resume != null -> "从 ${Fmt.clock(resume)} 继续" + if (s != null) "（${target.label.removePrefix("$title ")}）" else ""
                                        s != null -> "播放 " + target.label.removePrefix("$title ")
                                        else -> "播放"
                                    },
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            GlassActionRow(Modifier.padding(top = 12.dp)) {
                                if (resume != null) GlassAction(Icons.Rounded.Replay, "从头播放", onClick = { target?.let { play(it.file, it.label, fromStart = true) } })
                                GlassAction(Icons.Rounded.Edit, "认错了", onClick = { nav.open(LibraryMatchRoute(LibraryRepository.FIX_PREFIX + kind + ":" + id, queue = false)) })
                                GlassAction(Icons.Rounded.Info, "媒体信息", onClick = { nav.open(LibraryInfoRoute(kind, id)) })
                                GlassAction(Icons.Rounded.Refresh, "重新刮削", onClick = { scope.launch { container.media.library.rescanItem(kind, id); snackbar.showSnackbar("已开始重新刮削") } })
                            }
                        }
                    } else FlowRow(Modifier.padding(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val resume = target?.record?.takeIf { !it.finished && it.positionMs > 0 }?.positionMs
                        Button(onClick = { target?.let { play(it.file, it.label) } }, enabled = target != null, modifier = Modifier.focusRequester(focus)) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    target == null -> "没有可播放的文件"
                                    resume != null -> "从 ${Fmt.clock(resume)} 继续" + if (s != null) "（${target.label.removePrefix("$title ")}）" else ""
                                    s != null -> "播放 " + target.label.removePrefix("$title ")
                                    else -> "播放"
                                },
                            )
                        }
                        if (resume != null) {
                            FilledTonalButton(onClick = { play(target.file, target.label, fromStart = true) }) {
                                Icon(Icons.Rounded.Replay, null)
                                Spacer(Modifier.width(6.dp))
                                Text("从头播放")
                            }
                        }
                        OutlinedButton(onClick = { nav.open(LibraryMatchRoute(LibraryRepository.FIX_PREFIX + kind + ":" + id, queue = false)) }) {
                            Icon(Icons.Rounded.Edit, null)
                            Spacer(Modifier.width(6.dp))
                            Text("认错了")
                        }
                        OutlinedButton(onClick = { nav.open(LibraryInfoRoute(kind, id)) }) {
                            Icon(Icons.Rounded.Info, null)
                            Spacer(Modifier.width(6.dp))
                            Text("媒体信息")
                        }
                        OutlinedButton(onClick = { scope.launch { container.media.library.rescanItem(kind, id); snackbar.showSnackbar("已开始重新刮削") } }) {
                            Icon(Icons.Rounded.Refresh, null)
                            Spacer(Modifier.width(6.dp))
                            Text("重新刮削")
                        }
                    }
                }
                val plot = m?.plot ?: s?.plot
                if (!plot.isNullOrBlank()) {
                    item(key = "plot") {
                        Text(plot, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = gutter, vertical = 12.dp).widthIn(max = 760.dp))
                    }
                }
                if (m != null) {
                    item(key = "versions-title") { SectionTitle("版本", Modifier.padding(horizontal = titleGutter)) }
                    itemsIndexed(movieFiles, key = { _, f -> "v" + f.ref.path }) { vi, f ->
                        val r = records[recordKey(f.ref)]
                        val rank = resolutionRank(f)
                        // 手机：几个版本拼成一张玻璃面板
                        LibGroupItem(vi, movieFiles.size, Modifier.padding(horizontal = gutter - 8.dp)) {
                            FocusListRow(
                                title = listOfNotNull(f.versionLabel ?: f.resolution, f.ref.size.takeIf { it >= 0 }?.let(Fmt::size)).joinToString("，").ifEmpty { MediaPaths.name(f.ref.path) } + (f.part?.let { "，第 $it 部分" } ?: ""),
                                subtitle = listOfNotNull(
                                    MediaPaths.name(f.ref.path),
                                    r?.let { if (it.finished) "已看完" else "看到 ${Fmt.clock(it.positionMs)}" },
                                    f.subtitles.size.takeIf { it > 0 }?.let { "字幕 $it" },
                                ).joinToString("，"),
                                leading = { ListIcon(if (rank >= 720) Icons.Rounded.Hd else Icons.Rounded.Sd) },
                                selected = f.ref == target?.file?.ref,
                                onClick = { play(f, title) },
                            )
                        }
                    }
                }
                if (s != null) {
                    item(key = "seasons") {
                        LazyRow(contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(seasons, key = { "season" + it.number }) { season ->
                                FilterChip(
                                    selected = season.number == currentSeason?.number,
                                    onClick = { seasonNo = season.number },
                                    label = { Text((season.title ?: if (season.number == 0) "特别篇" else "第 ${season.number} 季") + "  ${season.episodes.size} 集") },
                                    colors = glassChipColors(), border = glassChipBorder(season.number == currentSeason?.number),
                                )
                            }
                        }
                    }
                    val seasonEpisodes = currentSeason?.episodes.orEmpty().sortedBy { it.episode }
                    itemsIndexed(seasonEpisodes, key = { _, e -> "ep" + e.season + "-" + e.episode + e.files.firstOrNull()?.ref?.path }) { ei, e ->
                        val f = e.files.maxByOrNull(::resolutionRank)
                        val r = f?.let { records[recordKey(it.ref)] }
                        // 手机：一季的集数拼成一张玻璃面板
                        LibGroupItem(ei, seasonEpisodes.size, Modifier.padding(horizontal = gutter - 8.dp)) {
                            FocusListRow(
                                title = "${e.episode}${e.episodeEnd?.let { "-$it" } ?: ""}. ${e.title ?: "第 ${e.episode} 集"}",
                                subtitle = listOfNotNull(
                                    e.airDate,
                                    e.runtimeMinutes?.let(Fmt::runtime),
                                    r?.let { if (it.finished) "已看完" else "看到 ${Fmt.clock(it.positionMs)}" },
                                    if (e.files.size > 1) "${e.files.size} 个版本" else null,
                                ).joinToString("，").ifEmpty { null },
                                leading = { if (r?.finished == true) Icon(Icons.Rounded.Check, "已看") else Text("${e.episode}", style = MaterialTheme.typography.titleMedium) },
                                selected = f?.ref == target?.file?.ref,
                                dimmed = f == null,
                                onClick = { f?.let { play(it, "$title S%02dE%02d".format(e.season, e.episode) + (e.title?.let { t -> " $t" } ?: "")) } },
                            )
                        }
                    }
                }
                val cast: List<LibraryPerson> = m?.cast ?: s?.cast.orEmpty()
                if (cast.isNotEmpty() || !m?.directors.isNullOrEmpty()) {
                    item(key = "cast-title") { SectionTitle("演职员", Modifier.padding(horizontal = titleGutter)) }
                    item(key = "cast") {
                        val people = m?.directors.orEmpty().map { LibraryPerson(it, role = "导演") } + cast.sortedBy { it.order }.take(20)
                        LazyRow(contentPadding = PaddingValues(horizontal = gutter), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(people, key = { it.name + it.role }) { p ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(80.dp)) {
                                    LetterAvatar(p.name.take(1), size = 64.dp, image = p.profileUrl)
                                    Text(p.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                                    p.role?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                }
                val links = externalLinks(m?.ids ?: s!!.ids, s != null)
                if (links.isNotEmpty()) {
                    item(key = "links") {
                        FlowRow(Modifier.padding(horizontal = gutter, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            links.forEach { (name, url) ->
                                AssistChip(
                                    onClick = { if (!openUrl(context, url)) scope.launch { snackbar.showSnackbar("没有浏览器") } }, label = { Text(name) },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)) },
                                    colors = glassAssistChipColors(), border = glassAssistChipBorder(),
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

/** 一个来源的评分：来源标签 + 数值，两个来源并排。 */
@Composable
private fun RatingBadge(label: String, value: Double?) {
    if (value == null || value <= 0) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        SourceTag(label)
        Spacer(Modifier.width(4.dp))
        Text("%.1f".format(value), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun FieldSource(field: String, source: String, locked: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(field, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(4.dp))
        SourceTag(source)
        if (locked) LockMark(Modifier.padding(start = 2.dp))
    }
}

// ============================================================================================ 媒体信息

/** S21「媒体信息」：每个字段从哪来、锁定、手动改、换海报。 */
@Composable
fun LibraryInfoScreen(container: AppContainer, nav: Navigator, kind: String, id: String) {
    val store = container.media.store
    val repo = container.media.library
    val scope = rememberCoroutineScope()
    val flow = remember(kind, id) {
        if (kind == RoomLibraryStore.KIND_MOVIE) store.observeMovie(id).map { p -> p?.let { Info.of(it.first) to it.second } }
        else store.observeShow(id).map { p -> p?.let { Info.of(it.first) to it.second } }
    }
    val data by flow.collectAsState(initial = null)
    var editing by remember { mutableStateOf<LockableField?>(null) }
    val (info, locks) = data ?: (null to emptySet())

    val tv = LocalIsTv.current
    // 手机（设计稿 S21「媒体信息」）：这部的海报铺成氛围底，字段拼成一张玻璃面板
    LibraryPage("媒体信息", nav::back, ambient = info?.posterUrl, actions = {
        PageAction(Icons.Rounded.Refresh, "重新刮削", onClick = { scope.launch { repo.rescanItem(kind, id) } })
    }) { padding ->
        if (info == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@LibraryPage
        }
        val gutter = horizontalGutter()
        val src = sourceLabel(info.source)
        val titleInset = 8.dp - phoneDp(8.dp)
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter - 8.dp, vertical = 8.dp))) {
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    Text(info.title, style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold))
                    Text(
                        listOfNotNull(
                            info.ids.tmdb?.let { "TMDB ${if (kind == RoomLibraryStore.KIND_MOVIE) "电影" else "剧集"} $it" },
                            info.ids.imdb?.let { "IMDb $it" },
                            info.ids.tvdb?.let { "TheTVDB $it" },
                        ).joinToString("，").ifEmpty { "没有外部编号（只按文件名或 NFO 认出）" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { SectionTitle("海报", Modifier.padding(horizontal = titleInset)) }
            item { PosterChoices(container, kind, id, info) }
            item { SectionTitle("字段", Modifier.padding(horizontal = titleInset)) }
            val fields = listOf(
                Triple(LockableField.Title, "title", info.title),
                Triple(LockableField.OriginalTitle, "title", info.originalTitle ?: "—"),
                Triple(LockableField.Year, "year", info.year?.toString() ?: "—"),
                Triple(LockableField.Plot, "plot", info.plot ?: "—"),
                Triple(LockableField.Genres, "genres", info.genres.joinToString("、").ifEmpty { "—" }),
                Triple(
                    LockableField.Rating, "rating",
                    listOfNotNull(
                        info.rating?.let { "TMDB %.1f".format(it) },
                        info.doubanRating?.let { "豆瓣 %.1f".format(it) },
                        info.bangumiRating?.let { "Bangumi %.1f".format(it) },
                    ).joinToString(" / ").ifEmpty { "—" },
                ),
            )
            val rowCount = fields.size + if (info.cast.isNotEmpty()) 1 else 0
            itemsIndexed(fields, key = { _, f -> f.first.name }) { fi, (field, key, value) ->
                val locked = field in locks
                LibGroupItem(fi, rowCount, dividerStart = 18.dp) {
                FocusListRow(
                    title = field.label,
                    subtitle = value,
                    onClick = { editing = field },
                    trailing = {
                        // 空字段不标来源；有值时逐字段写出它来自哪里
                        if (value != "—") SourceTag(if (locked && info.source == MetadataSource.Manual) "手动" else info.fieldSources[key] ?: src)
                        IconButton(onClick = { scope.launch { repo.setLocked(kind, id, field, !locked) } }) {
                            Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, if (locked) "解锁" else "锁定", tint = if (locked) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
                }
            }
            if (info.cast.isNotEmpty()) {
                item {
                    LibGroupItem(fields.size, rowCount, dividerStart = 18.dp) {
                        FocusListRow(title = "演职员", subtitle = info.cast.take(8).joinToString("、") { it.name }, onClick = {}, trailing = { SourceTag(info.fieldSources["cast"] ?: src) })
                    }
                }
            }
            item {
                Text(
                    "点一个字段可以手动改；手动改过的字段会锁住，以后重新刮削也不覆盖。也可以点右边的锁手动锁定或解锁。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp),
                )
            }
        }
    }
    editing?.let { field ->
        val current = info ?: return@let
        var text by remember(field) {
            mutableStateOf(
                when (field) {
                    LockableField.Title -> current.title
                    LockableField.OriginalTitle -> current.originalTitle.orEmpty()
                    LockableField.Year -> current.year?.toString().orEmpty()
                    LockableField.Plot -> current.plot.orEmpty()
                    LockableField.Genres -> current.genres.joinToString("、")
                    LockableField.Rating -> current.rating?.toString().orEmpty()
                    else -> ""
                },
            )
        }
        GlassAlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("修改${field.label}") },
            text = {
                LibTextField(
                    text, { text = it }, label = { Text(field.label) }, singleLine = field != LockableField.Plot, minLines = if (field == LockableField.Plot) 4 else 1,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (field == LockableField.Year || field == LockableField.Rating) KeyboardType.Decimal else KeyboardType.Text),
                    supportingText = { if (field == LockableField.Genres) Text("用顿号或逗号分开") },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    editing = null
                    val t = text.trim()
                    val edit = when (field) {
                        LockableField.Title -> FieldEdit(title = t.ifEmpty { null })
                        LockableField.OriginalTitle -> FieldEdit(originalTitle = t)
                        LockableField.Year -> FieldEdit(year = t.toIntOrNull())
                        LockableField.Plot -> FieldEdit(plot = t)
                        LockableField.Genres -> FieldEdit(genres = t.split('、', ',', '，', '/').map { it.trim() }.filter { it.isNotEmpty() })
                        LockableField.Rating -> FieldEdit(rating = t.toDoubleOrNull())
                        else -> FieldEdit()
                    }
                    scope.launch { repo.edit(kind, id, edit) }
                }) { Text("保存并锁定") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } },
        )
    }
}

/** 媒体信息页用的统一视图（电影和剧集共用）。 */
private data class Info(
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val plot: String?,
    val genres: List<String>,
    val rating: Double?,
    val doubanRating: Double?,
    val bangumiRating: Double?,
    val ids: LibraryIds,
    val source: MetadataSource,
    val posterUrl: String?,
    val posterFile: MediaFileRef?,
    val cast: List<LibraryPerson>,
    /** 找同目录图片用的目录。 */
    val folder: MediaFileRef?,
    /** 各数据源给的海报（S21「海报 N 张可选」）。 */
    val posterCandidates: Map<String, String> = emptyMap(),
    /** 每个字段的来源（title / plot / genres / cast / poster → NFO / TMDB / 豆瓣 / Bangumi）。 */
    val fieldSources: Map<String, String> = emptyMap(),
) {
    companion object {
        fun of(m: LibraryMovie) = Info(
            m.title, m.originalTitle, m.year, m.plot, m.genres, m.rating, m.doubanRating, m.bangumiRating, m.ids, m.source, m.artwork.posterUrl, m.artwork.posterFile, m.cast,
            m.files.firstOrNull()?.ref?.let { MediaFileRef(it.sourceId, MediaPaths.parent(it.path)) },
            m.posterCandidates, m.fieldSources,
        )

        fun of(s: LibraryShow) = Info(
            s.title, s.originalTitle, s.year, s.plot, s.genres, s.rating, s.doubanRating, s.bangumiRating, s.ids, s.source, s.artwork.posterUrl, s.artwork.posterFile, s.cast,
            s.folder ?: LibraryMerge.showFiles(s).firstOrNull()?.let { MediaFileRef(it.sourceId, MediaPaths.parent(it.path)) },
            s.posterCandidates, s.fieldSources,
        )
    }
}

/** 换图：当前的、TMDB 的、NAS 上同目录的图片。 */
@Composable
private fun PosterChoices(container: AppContainer, kind: String, id: String, info: Info) {
    val scope = rememberCoroutineScope()
    val nasImages by produceState<List<MediaFileRef>>(emptyList(), info.folder) {
        val folder = info.folder ?: return@produceState
        value = runCatching {
            container.media.drives.fileSystem(folder.sourceId).list(folder.path).entries
                .filter { !it.isDirectory && it.kind == MediaKind.Image }
                .take(12)
                .map { MediaFileRef(folder.sourceId, it.path, it.size, it.modified) }
        }.getOrDefault(emptyList())
    }
    val choices = buildList<Pair<String, Any?>> {
        info.posterUrl?.let { add("当前" to it) }
        // 各数据源给的海报都留着（S21「海报 3 张可选」）
        info.posterCandidates.forEach { (label, url) -> if (url != info.posterUrl) add(label to url) }
        nasImages.forEach { add("NAS" to it) }
    }
    if (choices.isEmpty()) {
        EmptyHint("没有可选的海报。填了 TMDB 密钥后重新刮削，或者在 NAS 上同目录放一张 poster.jpg。")
        return
    }
    val tv = LocalIsTv.current
    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(choices.size) { i ->
            val (label, value) = choices[i]
            val selected = (value is String && value == info.posterUrl && info.posterFile == null) || (value is MediaFileRef && value.path == info.posterFile?.path)
            val image = if (value is MediaFileRef) rememberRefImage(container, value) else value
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
                FocusBox(onClick = {
                    scope.launch {
                        if (value is MediaFileRef) container.media.library.setPoster(kind, id, null, value)
                        else container.media.library.setPoster(kind, id, value as String, null)
                    }
                }, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f), shape = RoundedCornerShape(if (tv) 12.dp else 16.dp)) {
                    Box(Modifier.fillMaxSize().background(if (tv) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .42f))) {
                        if (image != null) AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        if (selected) Icon(Icons.Rounded.CheckCircle, "当前", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                SourceTag(label)
            }
        }
    }
}

// ============================================================================================ 待确认

@Composable
fun LibraryUnmatchedScreen(container: AppContainer, nav: Navigator) {
    val items by container.media.store.observeUnmatched().collectAsState(initial = null)
    LibraryPage("待确认", nav::back, subtitle = items?.let { "${it.size} 个文件等你确认" }) { padding ->
        val list = items
        when {
            list == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            list.isEmpty() -> MessageBox(Icons.Rounded.CheckCircle, "都处理完了", "没认准的文件会出现在这里，由你来选是哪一部。", Modifier.padding(padding))
            else -> LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = horizontalGutter() - 8.dp, vertical = 8.dp))) {
                // 手机：待确认的文件拼成一张玻璃面板
                itemsIndexed(list, key = { _, u -> u.id }) { i, u ->
                    LibGroupItem(i, list.size) {
                        FocusListRow(
                            title = u.parsedTitle.ifBlank { MediaPaths.name(u.files.firstOrNull()?.ref?.path.orEmpty()) },
                            subtitle = listOfNotNull(MediaPaths.name(u.files.firstOrNull()?.ref?.path.orEmpty()), u.reason).joinToString("，"),
                            leading = { ListIcon(if (u.candidates.size > 1) Icons.AutoMirrored.Rounded.Help else Icons.Rounded.Search) },
                            trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                            onClick = { nav.open(LibraryMatchRoute(u.id)) },
                        )
                    }
                }
            }
        }
    }
}

/**
 * S21「这是哪一部？」：识别结果 Chip、搜索、候选（写出对得上和对不上的地方）、记住规则、粘贴链接、忽略。
 * 没有 TMDB 密钥时改成手动填片名和年份。
 */
@Composable
fun LibraryMatchScreen(container: AppContainer, nav: Navigator, route: LibraryMatchRoute) {
    val repo = container.media.library
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val queue by container.media.store.observeUnmatched().collectAsState(initial = emptyList())
    var currentId by rememberSaveable { mutableStateOf(route.unmatchedId) }
    val item by produceState<UnmatchedItem?>(null, currentId) { value = repo.unmatched(currentId) }
    val hasTmdb by produceState<Boolean?>(null) { value = repo.hasTmdb() }
    var query by rememberSaveable(currentId) { mutableStateOf("") }
    var year by rememberSaveable(currentId) { mutableStateOf("") }
    var candidates by remember(currentId) { mutableStateOf<List<MatchCandidate>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var chosen by remember(currentId) { mutableStateOf<MatchCandidate?>(null) }
    var remember by remember(currentId) { mutableStateOf(false) }
    var asShow by remember(currentId) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var linkDialog by remember { mutableStateOf(false) }
    // S21「识别结果」的 Chip 可改：改片名 / 年份会直接用于搜索
    var chipTitle by remember(currentId) { mutableStateOf("") }
    var chipYear by remember(currentId) { mutableStateOf("") }
    var chipEpisode by remember(currentId) { mutableStateOf<Int?>(null) }
    var chipResolution by remember(currentId) { mutableStateOf<String?>(null) }
    var editingChip by remember { mutableStateOf<MatchChip?>(null) }

    val it0 = item
    LaunchedEffect(it0?.id) {
        val u = it0 ?: return@LaunchedEffect
        val parsed0 = u.files.firstOrNull()?.let { FilenameParser.parse(it.ref.path) }
        chipTitle = u.parsedTitle.ifBlank { parsed0?.title.orEmpty() }
        chipYear = (u.parsedYear ?: parsed0?.year)?.toString().orEmpty()
        chipEpisode = parsed0?.episode
        chipResolution = parsed0?.resolution
        query = chipTitle
        year = chipYear
        asShow = u.kind == MediaGuess.Episode
        candidates = u.candidates.takeIf { c -> c.isNotEmpty() }
        chosen = null
        error = null
    }

    fun next() {
        val others = queue.filter { it.id != currentId }
        if (route.queue && others.isNotEmpty()) currentId = others.first().id else nav.back()
    }

    fun search() {
        val u = item ?: return
        if (query.isBlank()) return
        searching = true
        error = null
        scope.launch {
            runCatching { repo.search(query, year.toIntOrNull(), u.kind == MediaGuess.Episode) }
                .onSuccess { c -> candidates = c; chosen = null }
                .onFailure { e -> error = e.message }
            searching = false
        }
    }

    LaunchedEffect(hasTmdb, it0?.id) { if (hasTmdb == true && it0 != null && candidates == null) search() }

    // S21 电视「待确认」：手机扫码搜索，结果在电视上确认
    val qrRoute = remember { UnmatchedQrRoute(repo) }
    var qrGeneration by remember { mutableStateOf(0) }
    var qrSession by remember { mutableStateOf<UnmatchedQrSession?>(null) }
    var phonePick by remember { mutableStateOf<PhonePick?>(null) }
    var qrRemaining by remember { mutableLongStateOf(UnmatchedQrRoute.SESSION_MILLIS / 1000) }
    DisposableEffect(Unit) {
        container.server.register(qrRoute)
        onDispose {
            container.server.unregister(qrRoute)
            qrRoute.stop()
        }
    }
    LaunchedEffect(it0?.id, qrGeneration) {
        val u = it0 ?: return@LaunchedEffect
        qrRoute.stop()
        qrSession = qrRoute.start(u.id, u.kind == MediaGuess.Episode)
    }
    LaunchedEffect(qrSession) {
        val s = qrSession ?: return@LaunchedEffect
        while (true) {
            s.takePick()?.let { phonePick = it }
            qrRemaining = s.remainingSeconds()
            delay(500)
        }
    }
    LaunchedEffect(phonePick) {
        val p = phonePick ?: return@LaunchedEffect
        if (p.unmatchedId == currentId) {
            query = p.candidate.title
            year = p.candidate.year?.toString().orEmpty()
            candidates = listOf(p.candidate) + candidates.orEmpty()
                .filter { !(it.type == p.candidate.type && it.tmdbId == p.candidate.tmdbId) }
            chosen = p.candidate
        }
        phonePick = null
    }

    fun act(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            runCatching { block() }.onSuccess { next() }.onFailure { e -> error = e.message ?: "失败" }
            busy = false
        }
    }

    val position = queue.indexOfFirst { it.id == currentId }.takeIf { it >= 0 }?.let { "${it + 1} / ${queue.size}" }
    LibraryPage("这是哪一部？", nav::back, subtitle = if (route.queue) position else null) { padding ->
        val u = item
        if (u == null || hasTmdb == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@LibraryPage
        }
        val gutter = horizontalGutter()
        val parsed = remember(u.id) { u.files.firstOrNull()?.let { FilenameParser.parse(it.ref.path) } }
        LazyColumn(
            Modifier.fillMaxSize().pageInset(padding).onPreviewKeyEvent { e ->
                // 电视：右键跳过这个文件
                if (tv && route.queue && e.type == KeyEventType.KeyUp && e.key == Key.DirectionRight && queue.size > 1) { next(); true } else false
            },
            contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp)),
        ) {
            item {
                // 手机（设计稿 S21「这是哪一部？」）：文件和识别结果放进一张玻璃卡片
                Column(Modifier.fillMaxWidth().phoneGlass(RoundedCornerShape(24.dp)).padding(horizontal = phoneDp(16.dp), vertical = phoneDp(12.dp))) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Movie, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(u.files.firstOrNull()?.ref?.path.orEmpty() + if (u.files.size > 1) " 等 ${u.files.size} 个文件" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(u.reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
                // 文件名拆出来的 Chip（S21：点一个 Chip 可以改）
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    AssistChip(onClick = { editingChip = MatchChip.Title }, label = { Text(chipTitle.ifBlank { "片名" }) }, colors = glassAssistChipColors(), border = glassAssistChipBorder())
                    if (chipYear.isNotBlank()) AssistChip(onClick = { editingChip = MatchChip.Year }, label = { Text(chipYear) }, colors = glassAssistChipColors(), border = glassAssistChipBorder())
                    chipEpisode?.let { e ->
                        val label = parsed?.season?.let { "第 $it 季第 $e 集" } ?: "第 $e 集"
                        AssistChip(onClick = { editingChip = MatchChip.Episode }, label = { Text(label) }, colors = glassAssistChipColors(), border = glassAssistChipBorder())
                    }
                    chipResolution?.let { r -> AssistChip(onClick = { editingChip = MatchChip.Resolution }, label = { Text(r) }, colors = glassAssistChipColors(), border = glassAssistChipBorder()) }
                }
                }
            }
            if (tv && hasTmdb == true) {
                item(key = "phone-qr") {
                    PhoneSearchPanel(
                        session = qrSession,
                        remaining = qrRemaining,
                        chosenTitle = chosen?.title,
                        onRenew = { qrGeneration++ },
                    )
                }
            }
            if (hasTmdb == true) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = phoneDp(14.dp))) {
                        LibTextField(query, { query = it }, singleLine = true, label = { Text("片名") }, leadingIcon = { Icon(Icons.Rounded.Search, null) }, modifier = Modifier.weight(1f))
                        LibTextField(year, { year = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("年份") }, modifier = Modifier.width(96.dp), keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                        FilledTonalButton(onClick = ::search, enabled = !searching && query.isNotBlank()) { if (searching) LoadingIndicator(Modifier.size(20.dp)) else Text("搜索") }
                    }
                }
                item { SectionTitle("候选") }
                val list = candidates
                when {
                    list == null && searching -> item { Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
                    list.isNullOrEmpty() -> item { EmptyHint("没有找到。换个片名（比如英文原名）再搜，或者粘贴 TMDB / IMDb 链接。") }
                    else -> items(list, key = { it.type.path + it.tmdbId }) { c ->
                        // 手机：每个候选一张玻璃卡片，选中的整张换成 secondaryContainer
                        Box(Modifier.padding(vertical = phoneDp(4.dp)).phoneGlass(RoundedCornerShape(24.dp))) {
                            CandidateRow(c, u, parsed?.episode, selected = chosen == c) { chosen = c }
                        }
                    }
                }
                item {
                    val keyword = (parsed?.title ?: u.parsedTitle).trim()
                    if (keyword.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Checkbox(remember, { remember = it })
                            Text("以后文件名里有「$keyword」，都认成这一部", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // 手机（设计稿 `.scr-banner.glass`）：22 dp 圆角的玻璃横幅
                        Surface(
                            color = tvOr(MaterialTheme.colorScheme.secondaryContainer),
                            shape = RoundedCornerShape(if (tv) 12.dp else 22.dp),
                            modifier = Modifier.padding(top = phoneDp(12.dp)).phoneGlass(RoundedCornerShape(22.dp)),
                        ) {
                            Row(Modifier.padding(start = if (tv) 12.dp else 16.dp, top = 12.dp, bottom = 12.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("没有设置 TMDB 密钥，不能联网搜索候选。可以直接写下片名和年份，以后不会被覆盖。", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = { nav.open(LibrarySettingsRoute) }) { Text("去设置") }
                            }
                        }
                        LibTextField(query, { query = it }, singleLine = true, label = { Text("片名") }, modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp))
                        LibTextField(year, { year = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("年份（可不填）") }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number))
                        if (tv) {
                            SingleChoiceSegmentedButtonRow {
                                SegmentedButton(!asShow, { asShow = false }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("电影") }
                                SegmentedButton(asShow, { asShow = true }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("剧集") }
                            }
                        } else {
                            GlassSegmented(listOf("电影", "剧集"), if (asShow) 1 else 0, { asShow = it == 1 })
                        }
                    }
                }
            }
            error?.let { e -> item { Text(e, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp)) } }
            item {
                val canConfirm = !busy && (if (hasTmdb == true) chosen != null else query.isNotBlank())
                val confirm: () -> Unit = {
                    if (hasTmdb == true) chosen?.let { c -> act { repo.resolve(u, c, if (remember) (parsed?.title ?: u.parsedTitle) else null) } }
                    else act { repo.resolveManually(u, query, year.toIntOrNull(), asShow) }
                }
                Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    if (hasTmdb == true) {
                        TextButton(onClick = { linkDialog = true }) {
                            Icon(Icons.Rounded.Link, null)
                            Spacer(Modifier.width(4.dp))
                            Text("粘贴链接")
                        }
                    }
                    if (!u.id.startsWith(LibraryRepository.FIX_PREFIX)) {
                        TextButton(onClick = { act { repo.ignore(u) } }, enabled = !busy) {
                            Icon(Icons.Rounded.VisibilityOff, null)
                            Spacer(Modifier.width(4.dp))
                            Text("不是影片，忽略")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (route.queue && queue.size > 1) TextButton(onClick = ::next) { Text("下一个") }
                    if (tv) Button(onClick = confirm, enabled = canConfirm) { if (busy) LoadingIndicator(Modifier.size(20.dp)) else Text("确定") }
                }
                // 手机（设计稿 S21）：「确定」占满一行放在最下面
                if (!tv) {
                    Button(onClick = confirm, enabled = canConfirm, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(56.dp)) {
                        if (busy) LoadingIndicator(Modifier.size(20.dp)) else Text("确定")
                    }
                }
                }
            }
        }
    }
    if (linkDialog) {
        var text by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { linkDialog = false },
            icon = { Icon(Icons.Rounded.ContentPaste, null) },
            title = { Text("粘贴作品链接") },
            text = { LibTextField(text, { text = it }, label = { Text("TMDB、IMDb、TheTVDB、豆瓣或 Bangumi 链接") }, singleLine = true) },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { linkDialog = false; item?.let { u -> act { repo.resolveLink(u, text) } } }) { Text("按链接认") } },
            dismissButton = { TextButton(onClick = { linkDialog = false }) { Text("取消") } },
        )
    }
    editingChip?.let { field ->
        val initial = when (field) {
            MatchChip.Title -> chipTitle
            MatchChip.Year -> chipYear
            MatchChip.Episode -> chipEpisode?.toString().orEmpty()
            MatchChip.Resolution -> chipResolution.orEmpty()
        }
        var text by remember(field, currentId) { mutableStateOf(initial) }
        GlassAlertDialog(
            onDismissRequest = { editingChip = null },
            title = { Text("修改${field.label}") },
            text = {
                LibTextField(
                    text, { text = it }, label = { Text(field.label) }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = if (field == MatchChip.Year || field == MatchChip.Episode) KeyboardType.Number else KeyboardType.Text,
                    ),
                    supportingText = {
                        if (field == MatchChip.Title || field == MatchChip.Year) Text("改完直接用新片名 / 年份重新搜索候选")
                        else Text("只影响这一页显示，不改文件名")
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    when (field) {
                        MatchChip.Title -> { chipTitle = text.trim(); query = chipTitle; chosen = null; search() }
                        MatchChip.Year -> { chipYear = text.filter(Char::isDigit).take(4); year = chipYear; chosen = null; search() }
                        MatchChip.Episode -> chipEpisode = text.filter(Char::isDigit).toIntOrNull()
                        MatchChip.Resolution -> chipResolution = text.trim().ifBlank { null }
                    }
                    editingChip = null
                }) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editingChip = null }) { Text("取消") } },
        )
    }
}

/** 电视待确认页右侧 / 下方的扫码区（S21「都不对？用手机搜」）。 */
@Composable
private fun PhoneSearchPanel(
    session: UnmatchedQrSession?,
    remaining: Long,
    chosenTitle: String?,
    onRenew: () -> Unit,
) {
    val lanHost = LocalEndpoint.lanHost
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (lanHost != null && session != null) {
                Surface(color = Color.White, shape = RoundedCornerShape(12.dp)) {
                    QrCode(
                        UnmatchedQrRoute.qrUrl(LocalEndpoint.baseUrl(local = false), session.token),
                        Modifier.size(128.dp).padding(8.dp),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("都不对？用手机搜", style = MaterialTheme.typography.titleMedium)
                if (lanHost == null) {
                    Text("电视没有连上局域网，手机打不开搜索页。请先连上 Wi-Fi 或有线网络。", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("手机扫码后打字搜片名，或粘贴豆瓣、TMDB 链接；选中的结果会回到这里，确认后按「确定」采用。", style = MaterialTheme.typography.bodySmall)
                    chosenTitle?.let { Text("手机选了「$it」，按下面的「确定」采用。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
                    Text(
                        "二维码 ${remaining / 60}:%02d 后失效，只能用一次。".format(remaining % 60),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = onRenew) { Text("换一个二维码") }
                }
            }
        }
    }
}

/** 「识别结果」里可编辑的 Chip。 */
private enum class MatchChip(val label: String) {
    Title("片名"),
    Year("年份"),
    Episode("集数"),
    Resolution("画质"),
}

/** 一个候选：海报、片名、年份类型，一行写出对得上和对不上的地方。 */
@Composable
private fun CandidateRow(c: MatchCandidate, u: UnmatchedItem, episode: Int?, selected: Boolean, onClick: () -> Unit) {
    val problems = buildList {
        val y = u.parsedYear
        if (y != null && c.year != null && kotlin.math.abs(y - c.year!!) > 1) add("年份差 ${kotlin.math.abs(y - c.year!!)} 年")
        if (u.kind == MediaGuess.Episode && c.type == TmdbType.Movie) add(if (episode != null) "电影没有第 $episode 集" else "文件像剧集，这是电影")
        if (u.kind == MediaGuess.Movie && c.type == TmdbType.Tv) add("文件像电影，这是剧集")
    }
    val good = c.reasons.ifEmpty { if (problems.isEmpty()) listOf("片名对得上") else emptyList() }
    val tv = LocalIsTv.current
    FocusListRow(
        title = c.title + (c.originalTitle?.takeIf { it != c.title }?.let { "（$it）" } ?: ""),
        subtitle = listOfNotNull(c.year?.toString(), if (c.type == TmdbType.Tv) "剧集" else "电影", c.overview?.take(40)).joinToString("，") + "\n" +
            (if (problems.isEmpty()) good.joinToString("，") else problems.joinToString("；")),
        selected = selected,
        leading = {
            Box(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.clip(RoundedCornerShape(10.dp)))) {
                if (c.posterUrl != null) AsyncImage(c.posterUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Rounded.Movie, null, Modifier.align(Alignment.Center))
            }
        },
        trailing = {
            Icon(
                if (problems.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.Error, null,
                tint = if (problems.isEmpty()) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
            )
            RadioButton(selected, null)
            SourceTag("TMDB")
        },
        onClick = onClick,
    )
}
