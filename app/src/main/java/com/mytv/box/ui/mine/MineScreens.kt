package com.mytv.box.ui.mine

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import com.mytv.box.AppContainer
import com.mytv.box.BuildConfig
import com.mytv.box.data.AppSettings
import com.mytv.box.data.PaletteChoice
import com.mytv.box.data.ThemeMode
import com.mytv.box.data.UpdateChannel
import com.mytv.box.ui.components.AppIcon
import com.mytv.box.ui.components.BackButton
import com.mytv.box.ui.components.LoadingBox
import com.mytv.box.ui.navigation.SettingsRoute
import com.mytv.box.ui.navigation.LicenseTextRoute
import com.mytv.box.ui.navigation.LicensesRoute
import com.mytv.box.ui.navigation.SourcesRoute
import com.mytv.box.update.UpdateUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

const val SOURCE_URL = "https://github.com/mytv-android/myBox"

@Composable
private fun NavRow(icon: ImageVector, title: String, subtitle: String? = null, badge: Boolean = false, onClick: () -> Unit) {
    ListItem(
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (badge) Badge { Text("新") }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun MineScreen(container: AppContainer, open: (NavKey) -> Unit) {
    val update by container.updates.state.collectAsStateWithLifecycle()
    val hasUpdate = update is UpdateUiState.Available || update is UpdateUiState.ReadyToInstall
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("我的") },
            // 设计稿 S14：身份区右上角直接进设置
            actions = { IconButton(onClick = { open(SettingsRoute()) }) { Icon(Icons.Rounded.Settings, "设置") } },
        )
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { com.mytv.box.ui.records.VodMineSection(container, open) }
            item { com.mytv.box.ui.remote.RemoteMineSection(container, open) }
            item {
                Card {
                    NavRow(Icons.Rounded.Inventory2, "配置管理", "添加、切换 TVBox 配置和多仓") { open(SourcesRoute) }
                    NavRow(Icons.Rounded.Settings, "设置", "播放、直播、外观、网络、数据与同步") { open(SettingsRoute()) }
                }
            }
            item {
                Card {
                    NavRow(
                        Icons.Rounded.Info, "关于 myBox",
                        if (hasUpdate) "有新版本可以更新" else "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                        badge = hasUpdate,
                    ) { open(SettingsRoute(group = "about")) }
                    NavRow(Icons.Rounded.Gavel, "开源许可与第三方声明", "myBox 以 AGPL-3.0 开源") { open(LicensesRoute) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 开源许可

@Serializable
private data class Notices(val project: ProjectNotice, val libraries: List<LibraryNotice> = emptyList())

@Serializable
private data class ProjectNotice(
    val name: String, val license: String, val licenseFile: String,
    val source: String = SOURCE_URL, val copyright: String = "",
)

@Serializable
private data class LibraryNotice(
    val name: String, val artifacts: List<String> = emptyList(), val version: String = "",
    val license: String, val licenseFile: String, val url: String = "", val copyright: String = "",
)

private val noticeJson = Json { ignoreUnknownKeys = true }

@Composable
fun LicensesScreen(open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val notices by produceState<Notices?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("licenses/notices.json").use { noticeJson.decodeFromString(Notices.serializer(), it.reader().readText()) }
            }.getOrNull()
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text("开源许可与第三方声明") }, navigationIcon = { BackButton(back) }) }) { padding ->
        val n = notices
        if (n == null) { LoadingBox(Modifier.padding(padding)); return@Scaffold }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card {
                    ListItem(
                        headlineContent = { Text("${n.project.name} · ${n.project.license}") },
                        supportingContent = {
                            Text(
                                "${n.project.copyright}\n本程序是自由软件，依据 GNU Affero 通用公共许可证第 3 版发布，不附带任何担保。" +
                                    "通过网络向他人提供修改版时，须同时提供对应的源代码。\n源代码：${n.project.source}",
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { open(LicenseTextRoute("GNU AGPL-3.0", n.project.licenseFile)) },
                    )
                }
            }
            item { Text("第三方组件（${n.libraries.size}）", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            items(n.libraries, key = { it.name }) { lib ->
                ListItem(
                    headlineContent = { Text(if (lib.version.isBlank()) lib.name else "${lib.name} ${lib.version}") },
                    supportingContent = { Text(listOf(lib.license, lib.copyright).filter { it.isNotBlank() }.joinToString(" · ")) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { open(LicenseTextRoute(lib.name, lib.licenseFile)) },
                )
            }
        }
    }
}

@Composable
fun LicenseTextScreen(route: LicenseTextRoute, back: () -> Unit) {
    val context = LocalContext.current
    val text by produceState<String?>(null, route.file) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("licenses/${route.file}").use { it.reader().readText() } }.getOrElse { "找不到许可证文本：${route.file}" }
        }
    }
    Scaffold(topBar = { TopAppBar(title = { Text(route.title) }, navigationIcon = { BackButton(back) }) }) { padding ->
        val t = text
        if (t == null) { LoadingBox(Modifier.padding(padding)); return@Scaffold }
        SelectionContainer(Modifier.fillMaxSize().padding(padding)) {
            Text(
                t, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            )
        }
    }
}
