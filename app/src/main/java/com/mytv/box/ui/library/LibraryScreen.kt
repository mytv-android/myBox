package com.mytv.box.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.mytv.box.AppContainer
import com.mytv.box.ui.library.common.horizontalGutter
import com.mytv.box.ui.library.drive.DrivesSection
import com.mytv.box.ui.library.emby.EmbyHomeSection
import com.mytv.box.ui.library.scrape.LibraryMenuItems
import com.mytv.box.ui.library.scrape.LibraryWall
import com.mytv.box.ui.navigation.Navigator
import kotlinx.coroutines.launch

private enum class Segment(val key: String, val label: String, val icon: ImageVector) {
    Servers("servers", "媒体服务器", Icons.Rounded.Dns),
    Drives("drives", "NAS、网盘与本地", Icons.Rounded.FolderShared),
    Library("library", "影视库", Icons.Rounded.AutoAwesomeMosaic),
}

/**
 * 媒体库首页：媒体服务器（S15）、NAS、网盘与本地（S16）、影视库（S21）三个分段，记住上次停在哪一段。
 */
@Composable
fun LibraryScreen(container: AppContainer, nav: Navigator) {
    val prefs by container.media.settings.prefs.collectAsState(initial = null)
    var segment by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(prefs != null) { if (segment == null) prefs?.let { segment = it.lastSegment } }
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val current = Segment.entries.firstOrNull { it.key == segment } ?: Segment.Servers

    fun select(s: Segment) {
        segment = s.key
        scope.launch { container.media.settings.setLastSegment(s.key) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("媒体库") },
                actions = {
                    if (current == Segment.Library) {
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "更多") }
                            DropdownMenu(menu, { menu = false }) { LibraryMenuItems(container, nav, null, onDone = { menu = false }) }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = horizontalGutter()).widthIn(max = 720.dp).fillMaxWidth()) {
                Segment.entries.forEachIndexed { i, s ->
                    SegmentedButton(
                        selected = s == current,
                        onClick = { select(s) },
                        shape = SegmentedButtonDefaults.itemShape(i, Segment.entries.size),
                        icon = { SegmentedButtonDefaults.Icon(s == current) { Icon(s.icon, null) } },
                    ) { Text(s.label, maxLines = 1) }
                }
            }
            if (segment == null) return@Column
            when (current) {
                Segment.Servers -> EmbyHomeSection(container, nav)
                Segment.Drives -> DrivesSection(container, nav)
                Segment.Library -> LibraryWall(container, nav, rootId = null, onGoDrives = { select(Segment.Drives) })
            }
        }
    }
}
