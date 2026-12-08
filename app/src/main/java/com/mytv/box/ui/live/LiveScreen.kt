package com.mytv.box.ui.live

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.LiveGroup
import com.mytv.box.tvbox.Live
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.navigation.LivePlayerRoute
import com.mytv.box.ui.navigation.SourcesRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LiveUiState(
    val lives: List<Live> = emptyList(),
    /** [lives] 每一项在配置 `lives[]` 里的下标（播放页按下标找回直播源）。 */
    val configIndices: List<Int> = emptyList(),
    val selected: Int = 0,
    val loading: Boolean = false,
    val groups: List<LiveGroup> = emptyList(),
    val group: Int = 0,
    val error: String? = null,
)

class LiveViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(LiveUiState())
    val ui: StateFlow<LiveUiState> = _ui.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch {
            c.sources.state.collect { s ->
                val all = (s as? ConfigState.Ready)?.config?.lives.orEmpty()
                val indices = all.indices.filter { all[it].url.isNotBlank() }
                val lives = indices.map { all[it] }
                if (lives != _ui.value.lives) {
                    _ui.update { LiveUiState(lives = lives, configIndices = indices) }
                    if (lives.isNotEmpty()) select(0)
                }
            }
        }
    }

    fun select(i: Int) {
        val live = _ui.value.lives.getOrNull(i) ?: return
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(selected = i, loading = true, error = null, groups = emptyList(), group = 0) }
            runCatching { c.live.load(live) }
                .onSuccess { g -> _ui.update { it.copy(loading = false, groups = g) } }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.message ?: "加载失败") } }
        }
    }

    fun selectGroup(i: Int) = _ui.update { it.copy(group = i) }
}

@Composable
fun LiveScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val vm: LiveViewModel = viewModel { LiveViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    Scaffold(topBar = { TopAppBar(title = { Text("直播") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (ui.lives.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    itemsIndexed(ui.lives) { i, l ->
                        FilterChip(selected = i == ui.selected, onClick = { vm.select(i) }, label = { Text(l.name.ifBlank { "直播源 ${i + 1}" }) })
                    }
                }
            }
            when {
                ui.lives.isEmpty() -> MessageBox(
                    Icons.Rounded.LiveTv, "没有直播源", "当前配置里没有 lives 字段，或者还没有添加配置。",
                    primary = "管理配置" to { open(SourcesRoute) },
                )
                ui.loading -> LoadingBox(label = "正在加载频道")
                ui.error != null -> MessageBox(Icons.Rounded.CloudOff, "直播列表加载失败", ui.error, primary = "重试" to { vm.select(ui.selected) })
                else -> ChannelBrowser(ui, vm, open)
            }
        }
    }
}

/** 宽屏（平板、电视）左边分组、右边频道；窄屏分组在上方横向滚动。 */
@Composable
private fun ChannelBrowser(ui: LiveUiState, vm: LiveViewModel, open: (NavKey) -> Unit) {
    val channels = ui.groups.getOrNull(ui.group)?.channels.orEmpty()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val channelList = @Composable { modifier: Modifier ->
            LazyColumn(modifier, contentPadding = PaddingValues(bottom = 24.dp)) {
                items(channels, key = { it.name }) { ch ->
                    ListItem(
                        headlineContent = { Text(ch.name) },
                        supportingContent = if (ch.urls.size > 1) ({ Text("${ch.urls.size} 条线路") }) else null,
                        leadingContent = ch.logo?.let { logo ->
                            {
                                AsyncImage(logo, null, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                            }
                        },
                        colors = ListItemDefaults.colors(),
                        modifier = Modifier.clickable {
                            val group = ui.groups.getOrNull(ui.group)?.name.orEmpty()
                            open(LivePlayerRoute(ui.configIndices.getOrElse(ui.selected) { 0 }, group, ch.name))
                        },
                    )
                }
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                LazyColumn(Modifier.width(220.dp).fillMaxHeight(), contentPadding = PaddingValues(12.dp)) {
                    itemsIndexed(ui.groups) { i, g ->
                        NavigationDrawerItem(
                            label = { Text(g.name) }, badge = { Text("${g.channels.size}") },
                            selected = i == ui.group, onClick = { vm.selectGroup(i) },
                        )
                    }
                }
                channelList(Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    itemsIndexed(ui.groups) { i, g ->
                        FilterChip(selected = i == ui.group, onClick = { vm.selectGroup(i) }, label = { Text(g.name) })
                    }
                }
                Box(Modifier.weight(1f)) { channelList(Modifier.fillMaxSize()) }
            }
        }
    }
}
