package com.github.mytv.box.ui.extensions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.AppContainer
import com.github.mytv.box.conflux.ConfluxExtension
import com.github.mytv.box.conflux.ConfluxField
import com.github.mytv.box.conflux.ConfluxPackageRecord
import com.github.mytv.box.conflux.ConfluxRules
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.navigation.ConfluxInstanceRoute
import com.github.mytv.box.ui.navigation.ConfluxPackageRoute
import com.github.mytv.box.ui.navigation.ConfluxParamsRoute
import com.github.mytv.box.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------------------------
// 我的 › 扩展：Conflux 扩展包、订阅与实例（https://docs.conflux.one/）
// ---------------------------------------------------------------------------------------------

private val EXTENSION_ORDER = listOf("widget", "search", "list", "detail", "playback", "subtitle", "danmu", "timeline")

private fun typeLabel(type: String): String = when (type) {
    "widget" -> "小组件"
    "search" -> "搜索"
    "list" -> "列表"
    "detail" -> "详情"
    "playback" -> "播放"
    "subtitle" -> "字幕"
    "danmu" -> "弹幕"
    "timeline" -> "时间轴"
    else -> type
}

@Composable
fun ConfluxScreen(container: AppContainer, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val vm: ConfluxViewModel = viewModel { ConfluxViewModel(container, context) }
    val snapshot by vm.state.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }

    var installUrl by remember { mutableStateOf(false) }
    var addSubscription by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.installFile(uri)
    }

    AmbientScaffold(
        title = "扩展",
        subtitle = "Conflux 扩展包、订阅与小组件",
        back = back,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            if (busy != null) {
                item {
                    Column(Modifier.padding(horizontal = Space.Page, vertical = 8.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(busy.orEmpty(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            item { SectionTitle("扩展包", action = if (snapshot.packages.isEmpty()) null else "${snapshot.packages.size} 个") }
            if (snapshot.packages.isEmpty()) {
                item {
                    PanelBox {
                        GlassPanel {
                            PanelRow(
                                "还没有扩展包",
                                icon = Icons.Rounded.Extension,
                                subtitle = "安装后，扩展会出现在首页片源与聚合搜索里；字幕、弹幕和时间轴在播放器里启用",
                                chevron = false,
                            )
                        }
                    }
                }
            } else {
                items(snapshot.packages, key = { it.id }) { record ->
                    val missing = ConfluxRules.missingRequired(record.manifest.settings, record.settings).isNotEmpty()
                    PanelBox {
                        GlassPanel {
                            PanelRow(
                                record.manifest.title.ifBlank { record.id },
                                icon = Icons.Rounded.Extension,
                                subtitle = packageSubtitle(record),
                                badge = if (missing) "缺设置" else null,
                                onClick = { open(ConfluxPackageRoute(record.id)) },
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(Space.Section)) }
            item { SectionTitle("安装") }
            item {
                PanelBox {
                    GlassPanel {
                        PanelRow("从 URL 安装", icon = Icons.Rounded.Link, subtitle = "直接指向 .js 文件的 http(s) 地址", onClick = { installUrl = true })
                        PanelDivider()
                        PanelRow("从文件安装", icon = Icons.Rounded.UploadFile, subtitle = "选择本机的 .js 扩展包", onClick = { picker.launch(arrayOf("*/*")) })
                        PanelDivider()
                        PanelRow("添加订阅", icon = Icons.Rounded.RssFeed, subtitle = "目录里的扩展包会自动安装", onClick = { addSubscription = true })
                    }
                }
            }

            item { Spacer(Modifier.height(Space.Section)) }
            item { SectionTitle("订阅", action = if (snapshot.subscriptions.isEmpty()) null else "${snapshot.subscriptions.size} 个") }
            if (snapshot.subscriptions.isEmpty()) {
                item {
                    PanelBox {
                        GlassPanel {
                            PanelRow("还没有订阅", subtitle = "添加订阅地址后，新扩展包会自动出现", chevron = false)
                        }
                    }
                }
            } else {
                items(snapshot.subscriptions, key = { it.url }) { sub ->
                    PanelBox {
                        GlassPanel {
                            PanelRow(
                                sub.name.ifBlank { sub.url },
                                icon = Icons.Rounded.RssFeed,
                                subtitle = subscriptionSubtitle(sub.url, sub.fetchedAt, sub.catalog?.packages?.size ?: 0, sub.failures),
                                chevron = false,
                                onClick = { vm.refreshSubscription(sub.url) },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Switch(
                                            checked = sub.enabled,
                                            onCheckedChange = { vm.setSubscriptionEnabled(sub.url, it) },
                                        )
                                        IconButton(onClick = { vm.refreshSubscription(sub.url) }) {
                                            Icon(Icons.Rounded.Refresh, "刷新订阅")
                                        }
                                        IconButton(onClick = { vm.removeSubscription(sub.url) }) {
                                            Icon(Icons.Rounded.Delete, "删除订阅")
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (installUrl) {
        ConfluxUrlDialog(
            title = "从 URL 安装",
            label = "扩展包地址",
            confirm = "安装",
            onDismiss = { installUrl = false },
            onConfirm = { url ->
                installUrl = false
                vm.installUrl(url)
            },
        )
    }
    if (addSubscription) {
        ConfluxUrlDialog(
            title = "添加订阅",
            label = "订阅地址",
            confirm = "添加",
            onDismiss = { addSubscription = false },
            onConfirm = { url ->
                addSubscription = false
                vm.addSubscription(url)
            },
        )
    }
}

@Composable
private fun PanelBox(content: @Composable () -> Unit) {
    Box(Modifier.padding(horizontal = Space.Page, vertical = 6.dp)) { content() }
}

private fun packageSubtitle(record: ConfluxPackageRecord): String {
    val types = record.manifest.extensions.map { it.type }.distinct().joinToString(" / ") { typeLabel(it) }
    return buildString {
        append("v").append(record.manifest.version.ifBlank { "?" })
        if (types.isNotEmpty()) append(" · ").append(types)
        record.manifest.description?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
    }
}

private fun subscriptionSubtitle(url: String, fetchedAt: Long, count: Int, failures: List<String>): String {
    val time = if (fetchedAt > 0) SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(fetchedAt)) else "未刷新"
    return buildString {
        append(url).append(" · ").append(time)
        if (count > 0) append(" · ").append(count).append(" 个扩展包")
        if (failures.isNotEmpty()) append(" · ").append(failures.first())
    }
}

// ---------------------------------------------------------------------------------------------
// 扩展包详情
// ---------------------------------------------------------------------------------------------

@Composable
fun ConfluxPackageScreen(container: AppContainer, packageId: String, open: (NavKey) -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val vm: ConfluxViewModel = viewModel { ConfluxViewModel(container, context) }
    val snapshot by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val record = snapshot.packages.firstOrNull { it.id == packageId }
    if (record == null) {
        AmbientScaffold(title = "扩展包", back = back) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { Text("这个扩展包已经卸载", Modifier.padding(Space.Page)) }
        }
        return
    }
    key(record.id, record.manifest.version) {
        PackageContent(record, vm, open, back, snackbar)
    }
}

@Composable
private fun PackageContent(
    record: ConfluxPackageRecord,
    vm: ConfluxViewModel,
    open: (NavKey) -> Unit,
    back: () -> Unit,
    snackbar: SnackbarHostState,
) {
    val manifest = record.manifest
    var settings by remember { mutableStateOf<Map<String, JsonElement>>(ConfluxRules.mergeFields(manifest.settings, record.settings)) }
    var showRemove by remember { mutableStateOf(false) }
    LaunchedEffect(settings) {
        delay(500)
        vm.setSettings(record.id, settings)
    }

    AmbientScaffold(
        title = manifest.title.ifBlank { manifest.id },
        subtitle = "v${manifest.version.ifBlank { "?" }}${manifest.author?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
        back = back,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            manifest.description?.takeIf { it.isNotBlank() }?.let { description ->
                item {
                    Box(Modifier.padding(horizontal = Space.Page, vertical = 6.dp)) {
                        GlassPanel {
                            Text(
                                description,
                                Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            manifest.site?.takeIf { it.isNotBlank() }?.let { site ->
                item {
                    PanelBox {
                        GlassPanel {
                            PanelRow("项目主页", subtitle = site, chevron = false)
                        }
                    }
                }
            }

            if (manifest.settings.isNotEmpty()) {
                item { SectionTitle("包设置") }
                item {
                    Box(Modifier.padding(horizontal = Space.Page, vertical = 6.dp)) {
                        ConfluxFieldPanel(manifest.settings, settings, onChange = { settings = it })
                    }
                }
            }

            item { SectionTitle("扩展") }
            for (type in EXTENSION_ORDER) {
                val extensions = manifest.extensionsOf(type)
                if (extensions.isEmpty()) continue
                item(key = "type-$type") {
                    Text(
                        typeLabel(type),
                        Modifier.padding(start = Space.Page, end = Space.Page, top = 14.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(extensions, key = { "${it.type}/${it.id}" }) { ext ->
                    PanelBox {
                        ExtensionPanel(record, ext, vm, open)
                    }
                }
            }

            item { SectionTitle("管理") }
            item {
                PanelBox {
                    GlassPanel {
                        PanelRow(
                            "卸载扩展包",
                            icon = Icons.Rounded.Delete,
                            subtitle = "脚本、设置、实例与扩展存储都会删除",
                            onClick = { showRemove = true },
                        )
                    }
                }
            }
        }
    }

    if (showRemove) {
        ConfluxConfirmDialog(
            title = "卸载扩展包",
            message = "确定卸载「${manifest.title.ifBlank { manifest.id }}」？它在首页的条目和实例会一起消失。",
            confirm = "卸载",
            onDismiss = { showRemove = false },
            onConfirm = {
                showRemove = false
                vm.removePackage(record.id)
                back()
            },
        )
    }
}

@Composable
private fun ExtensionPanel(
    record: ConfluxPackageRecord,
    ext: ConfluxExtension,
    vm: ConfluxViewModel,
    open: (NavKey) -> Unit,
) {
    when (ext.type) {
        "widget" -> {
            val instances = record.instancesOf(ext.id)
            GlassPanel {
                PanelRow(
                    ext.title.ifBlank { ext.id },
                    icon = Icons.Rounded.Extension,
                    subtitle = widgetSubtitle(ext, instances.size),
                    chevron = false,
                )
                for (instance in instances) {
                    PanelDivider()
                    val merged = ConfluxRules.mergeFields(ext.params.orEmpty(), instance.params, ext.constants)
                    val missing = ConfluxRules.missingRequired(ext.params.orEmpty(), merged).isNotEmpty()
                    PanelRow(
                        instance.title?.takeIf { it.isNotBlank() } ?: ext.title.ifBlank { ext.id },
                        subtitle = instanceSummary(ext, instance.params, missing),
                        onClick = { open(ConfluxInstanceRoute(record.id, ext.id, instance.id)) },
                    )
                }
                PanelDivider()
                PanelRow(
                    "添加实例",
                    icon = Icons.Rounded.Add,
                    subtitle = "同一块小组件可以创建多个实例",
                    onClick = { open(ConfluxInstanceRoute(record.id, ext.id, null)) },
                )
            }
        }

        "search" -> {
            val hasParams = !ext.params.isNullOrEmpty()
            GlassPanel {
                PanelRow(
                    ext.title.ifBlank { ext.id },
                    subtitle = ext.description ?: "搜索结果来源",
                    value = if (hasParams) "参数" else null,
                    onClick = if (hasParams) {
                        { open(ConfluxParamsRoute(record.id, ext.id)) }
                    } else {
                        null
                    },
                )
            }
        }

        "subtitle", "danmu", "timeline" -> {
            GlassPanel {
                PanelRow(
                    ext.title.ifBlank { ext.id },
                    subtitle = ext.description ?: "播放器服务，与片源无关",
                    chevron = false,
                    trailing = {
                        Switch(
                            checked = record.isEnabled(ext),
                            onCheckedChange = { vm.setEnabled(record.id, record.extensionKey(ext), it) },
                        )
                    },
                )
            }
        }

        else -> {
            GlassPanel {
                PanelRow(
                    ext.title.ifBlank { ext.id },
                    subtitle = serviceSubtitle(ext),
                    value = typeLabel(ext.type),
                    chevron = false,
                )
            }
        }
    }
}

private fun widgetSubtitle(ext: ConfluxExtension, instanceCount: Int): String = buildString {
    append(ext.description.orEmpty().ifBlank { "首页小组件" })
    append(" · ").append(ext.template ?: "未知模板")
    append(" · ").append(instanceCount).append(" 个实例")
}

private fun instanceSummary(ext: ConfluxExtension, params: Map<String, JsonElement>, missing: Boolean): String {
    val fields = ext.params.orEmpty()
    val summary = fields.mapNotNull { field ->
        val value = params[field.name]
        if (value == null) null else "${field.title.ifBlank { field.name }}=${textOf(value)}"
    }.take(2).joinToString("，")
    return buildString {
        append(summary.ifBlank { "点击编辑参数" })
        if (missing) append(" · 缺少必填")
    }
}

private fun serviceSubtitle(ext: ConfluxExtension): String = when (ext.type) {
    "list" -> "全屏列表 · ${ext.style ?: "未声明样式"}"
    "detail", "playback" -> ext.accepts?.let { accepts ->
        "accepts：" + accepts.sources.joinToString(" / ") +
            (accepts.mediaTypes?.takeIf { it.isNotEmpty() }?.joinToString("、", prefix = " · ") ?: "")
    } ?: "未声明 accepts"
    else -> ext.description ?: ext.type
}

// ---------------------------------------------------------------------------------------------
// widget 实例 / search 参数编辑
// ---------------------------------------------------------------------------------------------

@Composable
fun ConfluxInstanceScreen(
    container: AppContainer,
    route: ConfluxInstanceRoute,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val vm: ConfluxViewModel = viewModel { ConfluxViewModel(container, context) }
    val snapshot by vm.state.collectAsStateWithLifecycle()
    val record = snapshot.packages.firstOrNull { it.id == route.packageId }
    val ext = record?.manifest?.extensions?.firstOrNull { it.type == "widget" && it.id == route.extensionId }
    if (record == null || ext == null) {
        AmbientScaffold(title = "实例", back = back) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { Text("扩展包或扩展已经不存在", Modifier.padding(Space.Page)) }
        }
        return
    }
    val existing = route.instanceId?.let { id -> record.instances.firstOrNull { it.id == id } }
    key(record.id, ext.id, route.instanceId) {
        var title by remember { mutableStateOf(existing?.title.orEmpty()) }
        var values by remember {
            mutableStateOf<Map<String, JsonElement>>(
                ConfluxRules.mergeFields(ext.params.orEmpty(), existing?.params.orEmpty(), ext.constants),
            )
        }
        var showDelete by remember { mutableStateOf(false) }

        AmbientScaffold(
            title = if (existing == null) "添加实例" else "编辑实例",
            subtitle = ext.title.ifBlank { ext.id },
            back = back,
            actions = {
                TextButton(onClick = {
                    vm.saveInstance(record.id, ext.id, existing?.id, title, values)
                    back()
                }) { Text("保存") }
            },
        ) { padding ->
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                item { SectionTitle("标题") }
                item {
                    PanelBox {
                        GlassPanel {
                            OutlinedTextField(
                                value = title,
                                onValueChange = { title = it },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                                label = { Text("看板标题（可留空）") },
                                supportingText = { Text("留空时用扩展声明里的标题") },
                                singleLine = true,
                            )
                        }
                    }
                }
                if (!ext.params.isNullOrEmpty()) {
                    item { SectionTitle("参数") }
                    item {
                        Box(Modifier.padding(horizontal = Space.Page, vertical = 6.dp)) {
                            ConfluxFieldPanel(ext.params.orEmpty(), values, onChange = { values = it })
                        }
                    }
                }
                if (existing != null) {
                    item { SectionTitle("管理") }
                    item {
                        PanelBox {
                            GlassPanel {
                                PanelRow("删除实例", icon = Icons.Rounded.Delete, onClick = { showDelete = true })
                            }
                        }
                    }
                }
            }
        }

        if (showDelete && existing != null) {
            ConfluxConfirmDialog(
                title = "删除实例",
                message = "从首页删掉这块小组件？扩展包和它其它实例不受影响。",
                confirm = "删除",
                onDismiss = { showDelete = false },
                onConfirm = {
                    showDelete = false
                    vm.removeInstance(record.id, existing.id)
                    back()
                },
            )
        }
    }
}

@Composable
fun ConfluxParamsScreen(
    container: AppContainer,
    route: ConfluxParamsRoute,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val vm: ConfluxViewModel = viewModel { ConfluxViewModel(container, context) }
    val snapshot by vm.state.collectAsStateWithLifecycle()
    val record = snapshot.packages.firstOrNull { it.id == route.packageId }
    val ext = record?.manifest?.extensions?.firstOrNull { it.type == "search" && it.id == route.extensionId }
    if (record == null || ext == null) {
        AmbientScaffold(title = "参数", back = back) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) { Text("扩展包或扩展已经不存在", Modifier.padding(Space.Page)) }
        }
        return
    }
    key(record.id, ext.id) {
        val saved = record.extensionParams["${ext.type}/${ext.id}"].orEmpty()
        var values by remember { mutableStateOf<Map<String, JsonElement>>(ConfluxRules.mergeFields(ext.params.orEmpty(), saved)) }
        AmbientScaffold(
            title = ext.title.ifBlank { ext.id },
            subtitle = "搜索扩展参数",
            back = back,
            actions = {
                TextButton(onClick = {
                    vm.setExtensionParams(record.id, "${ext.type}/${ext.id}", values)
                    back()
                }) { Text("保存") }
            },
        ) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 32.dp)) {
                item {
                    Box(Modifier.padding(horizontal = Space.Page, vertical = 8.dp)) {
                        ConfluxFieldPanel(ext.params.orEmpty(), values, onChange = { values = it })
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 小工具
// ---------------------------------------------------------------------------------------------

internal fun fieldSummary(fields: List<ConfluxField>, values: Map<String, JsonElement>): String =
    fields.mapNotNull { field ->
        val value = values[field.name] ?: return@mapNotNull null
        "${field.title.ifBlank { field.name }}=${textOf(value)}"
    }.take(3).joinToString("，")

@Composable
private fun PanelText(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = Space.Page, vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}
