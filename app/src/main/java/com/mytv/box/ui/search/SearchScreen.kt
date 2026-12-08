package com.mytv.box.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.data.ConfigState
import com.mytv.box.data.SiteResults
import com.mytv.box.ui.components.MessageBox
import com.mytv.box.ui.components.PosterCard
import com.mytv.box.ui.navigation.DetailRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val searched: String? = null,
    val running: Boolean = false,
    val results: List<SiteResults> = emptyList(),
)

class SearchViewModel(private val c: AppContainer) : ViewModel() {
    private val _ui = MutableStateFlow(SearchUiState())
    val ui: StateFlow<SearchUiState> = _ui.asStateFlow()
    private var job: Job? = null

    val hasConfig get() = c.sources.state.value is ConfigState.Ready

    fun onQuery(q: String) = _ui.update { it.copy(query = q) }

    fun search() {
        val q = _ui.value.query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(searched = q, running = true, results = emptyList()) }
            c.searchHistory.add(q)
            c.vod.search(q).collect { r -> _ui.update { it.copy(results = it.results + r) } }
            _ui.update { it.copy(running = false) }
        }
    }
}

@Composable
fun SearchScreen(container: AppContainer, open: (NavKey) -> Unit, initialKeyword: String? = null, back: (() -> Unit)? = null) {
    val vm: SearchViewModel = viewModel { SearchViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(initialKeyword) {
        if (!initialKeyword.isNullOrBlank() && ui.searched == null) { vm.onQuery(initialKeyword); vm.search() }
    }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = ui.query, onValueChange = vm::onQuery, singleLine = true,
                placeholder = { Text("搜索片名，所有可搜索的站点一起搜") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = if (ui.query.isNotEmpty()) ({ IconButton(onClick = { vm.onQuery("") }) { Icon(Icons.Rounded.Close, "清空") } }) else null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search() }),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            if (ui.running) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            val hits = ui.results.filter { it.items.isNotEmpty() }
            when {
                !vm.hasConfig -> MessageBox(Icons.Rounded.SearchOff, "还没有配置", "先在「我的 → 配置管理」里添加一个配置。")
                ui.searched == null -> Unit
                !ui.running && hits.isEmpty() -> MessageBox(
                    Icons.Rounded.SearchOff, "没有找到「${ui.searched}」",
                    ui.results.count { it.error != null }.takeIf { it > 0 }?.let { "其中 $it 个站点搜索失败或超时。" },
                )
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(hits, key = { it.site.key }) { r ->
                        Text(
                            "${r.site.name}（${r.items.size}）", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                            items(r.items, key = { it.vodId }) { item ->
                                Box(Modifier.width(112.dp)) {
                                    PosterCard(item, onClick = { open(DetailRoute(r.site.key, item.vodId, item.vodName, item.vodPic)) })
                                }
                            }
                        }
                    }
                    val failed = ui.results.filter { it.error != null }
                    if (failed.isNotEmpty() && !ui.running) {
                        item {
                            Row(Modifier.padding(16.dp)) {
                                Text(
                                    "搜索失败：" + failed.joinToString("、") { "${it.site.name}（${it.error}）" },
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
