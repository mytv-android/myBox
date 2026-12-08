package com.mytv.box.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.tvbox.VodDetail
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.navigation.DetailRoute
import com.mytv.box.ui.navigation.PlayerRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface DetailState {
    data object Loading : DetailState
    data class Ready(val detail: VodDetail) : DetailState
    data class Failed(val message: String) : DetailState
}

class DetailViewModel(private val c: AppContainer, private val route: DetailRoute) : ViewModel() {
    private val _state = MutableStateFlow<DetailState>(DetailState.Loading)
    val state: StateFlow<DetailState> = _state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = DetailState.Loading
            val src = c.vod.source(route.siteKey)
            if (src == null) { _state.value = DetailState.Failed("站点已不在当前配置里"); return@launch }
            _state.value = runCatching { src.detail(route.vodId) }.fold(
                onSuccess = { d -> if (d == null) DetailState.Failed("站点没有返回这部片子的详情") else DetailState.Ready(d) },
                onFailure = { DetailState.Failed(it.message ?: "加载失败") },
            )
        }
    }
}

@Composable
fun DetailScreen(container: AppContainer, route: DetailRoute, open: (NavKey) -> Unit, back: () -> Unit) {
    val vm: DetailViewModel = viewModel { DetailViewModel(container, route) }
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(route.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(back) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                DetailState.Loading -> LoadingBox()
                is DetailState.Failed -> MessageBox(Icons.Rounded.CloudOff, "详情加载失败", s.message, primary = "重试" to vm::load)
                is DetailState.Ready -> DetailContent(s.detail, route, open)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailContent(d: VodDetail, route: DetailRoute, open: (NavKey) -> Unit) {
    var line by rememberSaveable { mutableIntStateOf(0) }
    val current = d.lines.getOrNull(line)
    val play: (Int) -> Unit = { i ->
        val ep = current?.episodes?.getOrNull(i)
        if (ep != null) {
            val title = if (current.episodes.size > 1) "${d.vodName} · ${ep.name}" else d.vodName
            open(PlayerRoute(title = title, urls = listOf(ep.url), siteKey = route.siteKey, flag = current.flag))
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp)) {
                AsyncImage(
                    model = d.vodPic ?: route.pic, contentDescription = d.vodName, contentScale = ContentScale.Crop,
                    modifier = Modifier.width(120.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(12.dp)),
                )
                Spacer(Modifier.width(16.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(d.vodName, style = MaterialTheme.typography.headlineSmall)
                    val meta = listOfNotNull(d.vodYear, d.vodArea, d.typeName).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    d.vodRemarks?.takeIf { it.isNotBlank() }?.let {
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(8.dp)) {
                            Text(it, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                    d.vodDirector?.takeIf { it.isNotBlank() }?.let { Text("导演：$it", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    d.vodActor?.takeIf { it.isNotBlank() }?.let { Text("主演：$it", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    Spacer(Modifier.height(4.dp))
                    if (current != null && current.episodes.isNotEmpty()) {
                        Button(onClick = { play(0) }) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text("播放")
                        }
                    }
                }
            }
        }
        d.vodContent?.takeIf { it.isNotBlank() }?.let { content ->
            item {
                Text(
                    content.replace(Regex("<[^>]+>"), "").trim(), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
        if (d.lines.isEmpty()) {
            item { Text("站点没有给出播放地址", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error) }
        } else {
            item {
                Text("线路", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                ) {
                    itemsIndexed(d.lines) { i, l ->
                        FilterChip(selected = i == line, onClick = { line = i }, label = { Text("${l.flag}（${l.episodes.size}）") })
                    }
                }
            }
            item {
                Text("选集", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                ) {
                    current?.episodes?.forEachIndexed { i, ep ->
                        OutlinedButton(onClick = { play(i) }) { Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}
