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
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.mytv.box.ui.navigation.AboutRoute
import com.mytv.box.ui.navigation.AppearanceRoute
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
    Scaffold(topBar = { TopAppBar(title = { Text("我的") }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { com.mytv.box.ui.records.VodMineSection(container, open) }
            item { com.mytv.box.ui.remote.RemoteMineSection(container, open) }
            item {
                Card {
                    NavRow(Icons.Rounded.Inventory2, "配置管理", "添加、切换 TVBox 配置和多仓") { open(SourcesRoute) }
                    NavRow(Icons.Rounded.Palette, "外观", "深浅色、取色风格") { open(AppearanceRoute) }
                }
            }
            item {
                Card {
                    NavRow(
                        Icons.Rounded.Info, "关于 myBox",
                        if (hasUpdate) "有新版本可以更新" else "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                        badge = hasUpdate,
                    ) { open(AboutRoute) }
                    NavRow(Icons.Rounded.Gavel, "开源许可与第三方声明", "myBox 以 AGPL-3.0 开源") { open(LicensesRoute) }
                }
            }
        }
    }
}

@Composable
fun AppearanceScreen(container: AppContainer, back: () -> Unit) {
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text("外观") }, navigationIcon = { BackButton(back) }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("深浅色", style = MaterialTheme.typography.titleMedium)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { i, mode ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { scope.launch { container.settings.setThemeMode(mode) } },
                            shape = SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                        ) { Text(mode.label) }
                    }
                }
                Text("电视上始终使用深色。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ListItem(
                    headlineContent = { Text("跟随系统壁纸取色") },
                    supportingContent = { Text("关闭时用 myBox 的丝绒红") },
                    trailingContent = { Switch(checked = settings.dynamicColor, onCheckedChange = { v -> scope.launch { container.settings.setDynamicColor(v) } }) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            Column {
                Text("取色风格", style = MaterialTheme.typography.titleMedium)
                PaletteChoice.entries.forEach { p ->
                    Row(
                        Modifier.fillMaxWidth().selectable(
                            selected = settings.palette == p, role = Role.RadioButton,
                            enabled = !settings.dynamicColor,
                            onClick = { scope.launch { container.settings.setPalette(p) } },
                        ).padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = settings.palette == p, onClick = null, enabled = !settings.dynamicColor)
                        Text(p.label, Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
    val update by container.updates.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Scaffold(topBar = { TopAppBar(title = { Text("关于 myBox") }, navigationIcon = { BackButton(back) }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AppIcon(96.dp)
                    Spacer(Modifier.height(12.dp))
                    Text("myBox", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）" + if (BuildConfig.DEBUG) " · 调试版" else "",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "兼容 TVBox 配置的影视聚合播放器", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("应用内更新", style = MaterialTheme.typography.titleMedium)
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            UpdateChannel.entries.forEachIndexed { i, ch ->
                                SegmentedButton(
                                    selected = settings.updateChannel == ch,
                                    onClick = { scope.launch { container.settings.setUpdateChannel(ch) } },
                                    shape = SegmentedButtonDefaults.itemShape(i, UpdateChannel.entries.size),
                                ) { Text(ch.label) }
                            }
                        }
                        UpdatePanel(update, onCheck = container.updates::check, onDownload = container.updates::download, onInstall = { container.updates.install() })
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启动时自动检查", Modifier.weight(1f))
                            Switch(checked = settings.autoCheckUpdate, onCheckedChange = { v -> scope.launch { container.settings.setAutoCheckUpdate(v) } })
                        }
                    }
                }
            }
            item {
                Card {
                    NavRow(Icons.Rounded.Code, "源代码", "github.com/mytv-android/myBox") {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    HorizontalDivider()
                    NavRow(Icons.Rounded.Gavel, "开源许可与第三方声明", "GNU AGPL-3.0") { open(LicensesRoute) }
                }
            }
            item {
                Text(
                    "myBox 是自由软件：你可以依据 GNU Affero 通用公共许可证第 3 版（AGPL-3.0）再分发和修改它。" +
                        "myBox 不提供、不托管任何影视内容，所有片源都来自你自己添加的配置。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun UpdatePanel(state: UpdateUiState, onCheck: () -> Unit, onDownload: () -> Unit, onInstall: () -> Unit) {
    when (state) {
        UpdateUiState.Disabled -> Text("调试版不检查更新：包名和签名都和正式版不同。", style = MaterialTheme.typography.bodyMedium)
        UpdateUiState.Idle -> Button(onClick = onCheck) { Icon(Icons.Rounded.SystemUpdate, null); Text("  检查更新") }
        UpdateUiState.Checking -> { Text("正在检查…"); LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
        is UpdateUiState.UpToDate -> {
            Text("已是最新版本（最新发布 ${state.versionName}.${state.versionCode}）")
            OutlinedButton(onClick = onCheck) { Text("重新检查") }
        }
        is UpdateUiState.Available -> {
            val m = state.check.manifest
            Text("发现新版本 ${m.versionName}.${m.versionCode}", style = MaterialTheme.typography.titleSmall)
            m.notes.filter { it.isNotBlank() }.take(5).forEach { Text("· $it", style = MaterialTheme.typography.bodySmall) }
            Text("安装包 ${"%.1f".format(state.check.asset.size / 1048576.0)} MB，下载后校验 SHA-256", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onDownload) { Text("下载并安装") }
        }
        is UpdateUiState.Downloading -> {
            val p = if (state.total > 0) state.read.toFloat() / state.total else 0f
            Text("正在下载 ${(p * 100).toInt()}%")
            LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
        }
        is UpdateUiState.ReadyToInstall -> {
            Text("已下载并校验通过")
            Button(onClick = onInstall) { Text("安装") }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Text("首次安装需要在系统设置里允许 myBox「安装未知应用」，授权后回来再点一次安装。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        is UpdateUiState.Failed -> {
            Text(state.message, color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = if (state.retry != null) onDownload else onCheck) { Text("重试") }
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
