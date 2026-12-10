package com.github.mytv.box.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.mytv.box.AppContainer
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.GlassPills
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.drive.DrivesSection
import com.github.mytv.box.ui.library.emby.EmbyHomeSection
import com.github.mytv.box.ui.library.scrape.LibraryMenuItems
import com.github.mytv.box.ui.library.scrape.LibraryWall
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import kotlinx.coroutines.launch

private enum class Segment(val key: String, val label: String) {
    Servers("servers", "媒体服务器"),
    Drives("drives", "NAS、网盘与本地"),
    Library("library", "影视库"),
}

/**
 * 媒体库首页：媒体服务器（S15）、NAS、网盘与本地（S16）、影视库（S21）三个页签，记住上次停在哪一页。
 * 手机（设计稿 v0.7）：氛围底 + 34 sp 大标题，页签换成胶囊；媒体服务器页的氛围底取自「继续观看」第一项。
 * 电视保持原来的小标题栏与 M3 页签。
 */
@Composable
fun LibraryScreen(container: AppContainer, nav: Navigator) {
    val prefs by container.media.settings.prefs.collectAsState(initial = null)
    var segment by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(prefs != null) { if (segment == null) prefs?.let { segment = it.lastSegment } }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var embyAmbient by remember { mutableStateOf<String?>(null) }
    val current = Segment.entries.firstOrNull { it.key == segment } ?: Segment.Servers
    val tv = LocalIsTv.current

    fun select(s: Segment) {
        segment = s.key
        scope.launch { container.media.settings.setLastSegment(s.key) }
    }

    AmbientScaffold(
        title = "媒体库",
        ambient = if (current == Segment.Servers) embyAmbient else null,
        actions = {
            if (current == Segment.Library) {
                Box {
                    PageAction(Icons.Rounded.MoreVert, "更多", onClick = { menu = true })
                    DropdownMenu(menu, { menu = false }) { LibraryMenuItems(container, nav, null, onDone = { menu = false }) }
                }
                if (!tv) Spacer(Modifier.width(8.dp))
            }
        },
    ) { padding ->
        // 内容各自滚动；顶部接在标题栏下面，底部的 padding 交给各分段的列表（手机上含浮动底栏）
        val bottom = padding.calculateBottomPadding()
        Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            if (tv) {
                // 设计稿 S16：顶部是「媒体服务器 | NAS、网盘与本地」页签，S21 再加「影视库」
                PrimaryScrollableTabRow(selectedTabIndex = current.ordinal, edgePadding = horizontalGutter(), containerColor = Color.Transparent) {
                    Segment.entries.forEach { s ->
                        Tab(selected = s == current, onClick = { select(s) }, text = { Text(s.label, maxLines = 1) })
                    }
                }
            } else {
                GlassPills(
                    options = Segment.entries.map { it.label },
                    selected = current.ordinal,
                    onSelect = { select(Segment.entries[it]) },
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                )
            }
            if (segment == null) return@Column
            when (current) {
                Segment.Servers -> EmbyHomeSection(container, nav, bottomPadding = bottom, onAmbient = { embyAmbient = it })
                Segment.Drives -> DrivesSection(container, nav, bottomPadding = bottom)
                Segment.Library -> LibraryWall(container, nav, rootId = null, onGoDrives = { select(Segment.Drives) }, bottomPadding = bottom)
            }
        }
    }
}
