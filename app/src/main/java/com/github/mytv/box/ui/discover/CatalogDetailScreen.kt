package com.github.mytv.box.ui.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import coil3.compose.AsyncImage
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.heroImageUrl
import com.github.mytv.box.ui.navigation.SearchQueryRoute
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.vod.catalog.CatalogItem
import kotlinx.coroutines.launch

/** 电视目录详情：独立的二级页面，不使用手机底部弹层。 */
@Composable
fun CatalogDetailScreen(container: AppContainer, item: CatalogItem, open: (NavKey) -> Unit, back: () -> Unit) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val searchFocus = remember { FocusRequester() }
    LaunchedEffect(item.id) { searchFocus.requestFocus() }

    val search: () -> Unit = {
        if (container.vod.searchableSites().isEmpty()) {
            scope.launch { snackbar.showSnackbar("还没有可搜索的站点，先在源中心添加配置") }
        } else {
            back()
            open(SearchQueryRoute(item.title))
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        CatalogDetailBackdrop(item)
        Row(Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, top = 72.dp, bottom = 32.dp)) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(end = 36.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                item.originalTitle?.takeIf { it.isNotBlank() && it != item.title }?.let { original ->
                    item {
                        Text(original, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { CatalogDetailMeta(item) }
                item {
                    Button(
                        onClick = search,
                        modifier = Modifier.focusRequester(searchFocus).tvFocus(RoundedCornerShape(50)),
                    ) {
                        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("在已有源中查找")
                    }
                }
                item.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                    item {
                        Text(
                            overview,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
                item {
                    Text(
                        "目录数据来自 ${if (item.provider == "douban") "豆瓣" else "TMDB"}；是否可播以站点返回的详情与播放地址为准。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            CatalogDetailPoster(item)
        }
        IconButton(
            onClick = back,
            modifier = Modifier.padding(start = 28.dp, top = 16.dp).tvFocus(CircleShape),
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回")
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
    }
}

@Composable
private fun CatalogDetailBackdrop(item: CatalogItem) {
    val surface = MaterialTheme.colorScheme.surface
    val image = heroImageUrl(item.backdrop ?: item.poster)
    if (!image.isNullOrBlank()) {
        AsyncImage(
            model = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = .5f,
            modifier = Modifier.fillMaxSize(),
        )
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(
                0f to surface.copy(alpha = .96f),
                .52f to surface.copy(alpha = .82f),
                1f to surface.copy(alpha = .38f),
            ),
        ),
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to Color.Transparent,
                .62f to surface.copy(alpha = .35f),
                1f to surface,
            ),
        ),
    )
}

@Composable
private fun CatalogDetailMeta(item: CatalogItem) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                listOfNotNull(item.year?.toString(), item.typeLabel).joinToString(" · "),
                style = MaterialTheme.typography.titleMedium,
            )
            item.scoreLabel?.let { score ->
                Text(
                    "${item.ratingSource.orEmpty()} $score".trim(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        if (item.genres.isNotEmpty()) {
            Text(
                item.genres.joinToString(" / "),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CatalogDetailPoster(item: CatalogItem) {
    val image = item.poster ?: item.backdrop
    Box(
        Modifier.width(232.dp)
            .aspectRatio(2f / 3f)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!image.isNullOrBlank()) {
            AsyncImage(
                model = image,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Rounded.Movie, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
