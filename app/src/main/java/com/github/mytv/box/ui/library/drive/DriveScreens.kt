package com.github.mytv.box.ui.library.drive

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Router
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.AppContainer
import com.github.mytv.box.library.db.LibraryRootEntity
import com.github.mytv.box.library.drive.Drive
import com.github.mytv.box.library.drive.DriveConfig
import com.github.mytv.box.library.drive.DriveGroup
import com.github.mytv.box.library.drive.DriveType
import com.github.mytv.box.library.drive.MediaStoreFileSystem
import com.github.mytv.box.library.drive.MediaStoreSummary
import com.github.mytv.box.library.drive.SmbDevice
import com.github.mytv.box.library.drive.SmbDeviceKind
import com.github.mytv.box.library.drive.SmbFillRoute
import com.github.mytv.box.library.drive.SmbFillSession
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.smb.SmbLocation
import com.github.mytv.box.media.smb.SmbServerInfo
import com.github.mytv.box.media.smb.SmbShare
import com.github.mytv.box.ui.library.DriveAddSmbRoute
import com.github.mytv.box.ui.library.DriveBrowseRoute
import com.github.mytv.box.ui.library.DriveFormRoute
import com.github.mytv.box.ui.library.DriveSmbLoginRoute
import com.github.mytv.box.ui.library.common.EmptyHint
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.GlassSegmented
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.ListIcon
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.pageInset
import com.github.mytv.box.ui.library.common.pagePadding
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.library.emby.backToLibrary
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.vod.QrCode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun DriveType.icon(): ImageVector = when (this) {
    DriveType.Smb -> Icons.Rounded.Lan
    DriveType.WebDav -> Icons.Rounded.Dns
    DriveType.AList -> Icons.Rounded.Cloud
    DriveType.Saf -> Icons.Rounded.FolderOpen
    DriveType.MediaStore -> Icons.Rounded.Smartphone
    DriveType.Local -> Icons.Rounded.FolderOpen
}

fun DriveType.tag(): String = when (this) {
    DriveType.Smb -> "SMB"
    DriveType.WebDav -> "WebDAV"
    DriveType.AList -> "AList"
    DriveType.Saf -> "本机"
    DriveType.MediaStore -> "本机"
    DriveType.Local -> "本机"
}

/** 类型标签的配色（设计稿 `.kind`：SMB 赭、WebDAV 青、AList 紫），其它的为空。 */
private fun kindColors(text: String): Pair<Color, Color>? = when (text) {
    "SMB", "SMB1", "仅 SMB1" -> Color(0xFF5C3B2E) to Color(0xFFFFD8C8)
    "WebDAV" -> Color(0xFF2E4F57) to Color(0xFFC9F2FB)
    "AList" -> Color(0xFF4C3570) to Color(0xFFEAD9FF)
    else -> null
}

/** 位置图标方块的配色（设计稿 S16：SMB、WebDAV 用和类型标签同一组颜色，其它是默认的浅底）。 */
fun DriveType.iconColors(): Pair<Color, Color>? = when (this) {
    DriveType.Smb -> Color(0xFF5C3B2E) to Color(0xFFFFD8C8)
    DriveType.WebDav -> Color(0xFF2E4F57) to Color(0xFFC9F2FB)
    else -> null
}

@Composable
fun TypeTag(text: String) {
    if (!LocalIsTv.current) {
        // 手机（设计稿 `.app.v7 .kind`）：20 dp 高、6 dp 圆角的彩色小标签
        val (bg, fg) = kindColors(text) ?: (MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .6f) to MaterialTheme.colorScheme.onSurface)
        Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(6.dp)) {
            Text(text, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold), modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
        }
        return
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.small) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

/** 绿点：最近一次连接成功（S16「绿点表示最近一次连接成功」）。 */
@Composable
fun StatusDot(ok: Boolean) {
    Box(Modifier.size(8.dp).background(if (ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error, CircleShape))
}

/** 「手机存储」需要的权限是否已给。 */
private fun hasMediaPermission(context: Context) = MediaStoreFileSystem.hasPermission(context)

/** SAF 选中的目录 → 显示名。 */
private fun treeName(context: Context, uri: Uri): String {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
    val doc = runCatching { DocumentsContract.buildDocumentUriUsingTree(uri, docId) }.getOrNull()
    val name = doc?.let {
        runCatching {
            context.contentResolver.query(it, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
    }
    return name ?: docId.substringAfterLast(':').substringAfterLast('/').ifEmpty { "本机文件夹" }
}

// ============================================================================================ 位置列表

/**
 * 媒体库首页的「NAS、网盘与本地」分段：本机、NAS 与网盘、来自配置三组（S16 第二屏）。
 */
@Composable
fun DrivesSection(container: AppContainer, nav: Navigator, modifier: Modifier = Modifier, bottomPadding: Dp = 0.dp, header: LazyListScope.() -> Unit = {}) {
    val repo = container.media.drives
    val context = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val drives by repo.drives.collectAsState(initial = null)
    val roots by container.media.library.roots.collectAsState(initial = emptyList())
    var message by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Drive?>(null) }
    var renaming by remember { mutableStateOf<Drive?>(null) }
    var removing by remember { mutableStateOf<Drive?>(null) }
    var addOpen by remember { mutableStateOf(false) }

    var permissionTick by remember { mutableStateOf(0) }
    val mediaStore = drives?.firstOrNull { it.type == DriveType.MediaStore }

    fun openMediaStore() {
        scope.launch {
            val id = mediaStore?.id ?: repo.add(DriveType.MediaStore, "手机存储", "Movies、Download 等媒体目录", DriveConfig.MediaStore)
            nav.open(DriveBrowseRoute(id))
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionTick++
        if (result.values.any { it }) openMediaStore() else message = "没有读取视频的权限，手机存储里的视频列不出来。可以到系统设置里打开。"
    }
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .recoverCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val name = treeName(context, uri)
            val id = repo.add(DriveType.Saf, name, "本机文件夹", DriveConfig.Saf(uri.toString()))
            nav.open(DriveBrowseRoute(id))
        }
    }

    val mediaSummary by produceState<MediaStoreSummary?>(null, mediaStore?.id, permissionTick) {
        value = if (!hasMediaPermission(context)) {
            null
        } else {
            runCatching {
                MediaStoreFileSystem("summary", "手机存储", context, container.media.localStream).summary()
            }.getOrNull()
        }
    }
    val mediaSummaryText: String? = when {
        !hasMediaPermission(context) -> "点一下授权读取手机里的视频"
        mediaSummary == null -> "读不到手机存储"
        mediaSummary!!.count == 0 -> "没有找到视频"
        else -> summaryText(mediaSummary!!.buckets.filter { it != "其他" }, mediaSummary!!.count)
    }

    val gutter = horizontalGutter()
    val list = drives
    // 手机（设计稿 S16 v0.7）：每组一张玻璃面板，面板离屏幕边 16 dp，分组标题对齐 24 dp
    val side = phoneDp(8.dp)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = gutter - 8.dp, end = gutter - 8.dp, top = 8.dp, bottom = 8.dp + bottomPadding + phoneDp(Space.Section))) {
        header()
        if (list == null) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
            return@LazyColumn
        }
        val saf = list.filter { it.type == DriveType.Saf }
        val localCount = 1 + saf.size
        item { SectionTitle("本机", Modifier.padding(horizontal = 8.dp)) }
        item(key = "mediastore") {
            LibGroupItem(0, localCount, Modifier.padding(horizontal = side)) {
                FocusListRow(
                    title = "手机存储",
                    subtitle = mediaSummaryText,
                    leading = { ListIcon(Icons.Rounded.Smartphone) },
                    trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                    onClick = {
                        if (hasMediaPermission(context)) openMediaStore()
                        else permissionLauncher.launch(MediaStoreFileSystem.permissions)
                    },
                )
                // S16：视频占用 / 设备容量条（只统计视频文件，不含其它数据）
                mediaSummary?.takeIf { it.totalBytes > 0 }?.let { s ->
                    val used = (s.videoBytes.toDouble() / s.totalBytes).coerceIn(0.0, 1.0).toFloat()
                    Column(Modifier.padding(start = if (tv) 60.dp else 78.dp, end = 20.dp, bottom = if (tv) 8.dp else 12.dp)) {
                        LinearProgressIndicator(
                            progress = { used },
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        )
                        Text(
                            "视频 ${Fmt.size(s.videoBytes)} / 容量 ${Fmt.size(s.totalBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
        itemsIndexed(saf, key = { _, d -> d.id }) { i, d ->
            LibGroupItem(1 + i, localCount, Modifier.padding(horizontal = side)) {
                DriveRow(d, roots, onClick = { nav.open(DriveBrowseRoute(d.id)) }, onLongClick = { menuFor = d })
            }
        }
        val network = list.filter { it.group == DriveGroup.Network }
        item { SectionTitle("NAS 与网盘", Modifier.padding(horizontal = 8.dp)) }
        if (network.isEmpty()) item { EmptyHint("家里的 NAS、电脑共享和 WebDAV 网盘添加后出现在这里。") }
        itemsIndexed(network, key = { _, d -> d.id }) { i, d ->
            LibGroupItem(i, network.size, Modifier.padding(horizontal = side)) {
                DriveRow(d, roots, onClick = { nav.open(DriveBrowseRoute(d.id)) }, onLongClick = { menuFor = d })
            }
        }
        list.filter { it.group == DriveGroup.Config }.groupBy { it.configName }.forEach { (configName, group) ->
            item(key = "cfg-$configName") { SectionTitle("来自配置「${configName ?: "当前配置"}」", Modifier.padding(horizontal = 8.dp)) }
            itemsIndexed(group, key = { _, d -> d.id }) { i, d ->
                LibGroupItem(i, group.size, Modifier.padding(horizontal = side)) {
                    DriveRow(d, roots, onClick = { nav.open(DriveBrowseRoute(d.id)) }, onLongClick = null)
                }
            }
        }
        item(key = "add") {
            Box(Modifier.padding(horizontal = 8.dp, vertical = if (tv) 12.dp else 20.dp)) {
                FilledTonalButton(onClick = { addOpen = true }) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("添加 SMB、WebDAV 或网盘")
                }
                DropdownMenu(addOpen, { addOpen = false }) {
                    DropdownMenuItem(text = { Text("SMB 共享（NAS、电脑）") }, leadingIcon = { Icon(Icons.Rounded.Lan, null) }, onClick = { addOpen = false; nav.open(DriveAddSmbRoute) })
                    DropdownMenuItem(text = { Text("WebDAV") }, leadingIcon = { Icon(Icons.Rounded.Dns, null) }, onClick = { addOpen = false; nav.open(DriveFormRoute(DriveType.WebDav.name)) })
                    DropdownMenuItem(text = { Text("AList 网盘") }, leadingIcon = { Icon(Icons.Rounded.Cloud, null) }, onClick = { addOpen = false; nav.open(DriveFormRoute(DriveType.AList.name)) })
                    DropdownMenuItem(
                        text = { Text("本机文件夹") }, leadingIcon = { Icon(Icons.Rounded.FolderOpen, null) },
                        onClick = {
                            addOpen = false
                            try {
                                treeLauncher.launch(null)
                            } catch (_: ActivityNotFoundException) {
                                message = if (tv) "这台电视没有系统文件选择器，用「手机存储」浏览 U 盘和本机视频。" else "系统里没有文件选择器"
                            }
                        },
                    )
                }
            }
        }
    }

    menuFor?.let { d ->
        GlassAlertDialog(
            onDismissRequest = { menuFor = null },
            title = { Text(d.name) },
            text = {
                Column {
                    if (d.type == DriveType.WebDav || d.type == DriveType.AList) {
                        FocusListRow("编辑", onClick = { menuFor = null; nav.open(DriveFormRoute(d.type.name, d.id)) }, leading = { Icon(Icons.Rounded.Edit, null) })
                    } else {
                        FocusListRow("重命名", onClick = { menuFor = null; renaming = d }, leading = { Icon(Icons.Rounded.Edit, null) })
                    }
                    FocusListRow("删除这个位置", onClick = { menuFor = null; removing = d }, leading = { Icon(Icons.Rounded.Delete, null) })
                }
            },
            confirmButton = { TextButton(onClick = { menuFor = null }) { Text("关闭") } },
        )
    }
    renaming?.let { d ->
        var name by remember(d.id) { mutableStateOf(d.name) }
        GlassAlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("重命名") },
            text = { LibTextField(name, { name = it }, singleLine = true, label = { Text("名称") }) },
            confirmButton = { TextButton(onClick = { scope.launch { repo.rename(d.id, name.trim().ifEmpty { d.name }) }; renaming = null }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("取消") } },
        )
    }
    removing?.let { d ->
        val dRoots = roots.filter { it.driveId == d.id }
        GlassAlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除「${d.name}」？") },
            text = {
                Text(
                    "只是从 myBox 里移除这个位置，${if (d.type == DriveType.Saf || d.type == DriveType.MediaStore) "手机上" else "NAS 或网盘上"}的文件不会动。" +
                        if (dRoots.isNotEmpty()) "\n它下面的 ${dRoots.size} 个影视库也会一起移除。" else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        dRoots.forEach { container.media.library.removeRoot(it.id, removeItems = true) }
                        repo.remove(d.id)
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
    message?.let { m ->
        GlassAlertDialog(onDismissRequest = { message = null }, confirmButton = { TextButton(onClick = { message = null }) { Text("知道了") } }, text = { Text(m) })
    }
}

@Composable
private fun DriveRow(d: Drive, roots: List<LibraryRootEntity>, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val libs = roots.filter { it.driveId == d.id }
    val subtitle = buildList {
        add(d.summary)
        if (libs.isNotEmpty()) add(libs.joinToString("、") { "「${it.name}」" } + "已整理成影视库")
        d.lastError?.let { add("上次连接失败：$it") }
    }.filter { it.isNotBlank() }.joinToString("；")
    FocusListRow(
        title = d.name,
        subtitle = subtitle,
        leading = { d.type.iconColors().let { c -> ListIcon(d.type.icon(), c?.first, c?.second) } },
        trailing = {
            if (d.lastOkAt > 0 || d.lastError != null) StatusDot(d.lastError == null)
            TypeTag(d.info?.takeIf { d.type == DriveType.Smb && it.startsWith("SMB1") }?.let { "SMB1" } ?: d.type.tag())
        },
        onClick = onClick,
        onLongClick = onLongClick,
    )
}

// ============================================================================================ 添加 SMB：发现设备

private fun SmbDeviceKind.icon(): ImageVector = when (this) {
    SmbDeviceKind.Nas -> Icons.Rounded.Storage
    SmbDeviceKind.Computer -> Icons.Rounded.Computer
    SmbDeviceKind.Router -> Icons.Rounded.Router
    SmbDeviceKind.Unknown -> Icons.Rounded.Lan
}

@Composable
fun DriveAddSmbScreen(container: AppContainer, nav: Navigator) {
    val drives by container.media.drives.drives.collectAsState(initial = emptyList())
    var round by remember { mutableStateOf(0) }
    var devices by remember { mutableStateOf<List<SmbDevice>>(emptyList()) }
    var searching by remember { mutableStateOf(true) }
    LaunchedEffect(round) {
        searching = true
        runCatching { container.media.smbDiscovery.discover().collect { devices = it } }
        searching = false
    }
    var address by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var smb1 by remember { mutableStateOf<SmbDevice?>(null) }
    val tv = LocalIsTv.current
    // S16「文件名编码」：只对 SMB1 老设备显示，默认 GBK（简体中文旧设备最常见）
    var smb1Encoding by rememberSaveable { mutableStateOf("GBK") }
    var help by remember { mutableStateOf(false) }

    fun connectManual() {
        val loc = SmbLocation.parse(address)
        if (loc == null) {
            error = "认不出这个地址，写成 smb://192.168.1.10/影视 或 \\\\NAS\\影视"
            return
        }
        nav.open(DriveSmbLoginRoute(loc.host, loc.port, null, loc.share, loc.path))
    }

    LibraryPage("添加 SMB 共享", nav::back, actions = {
        if (searching) CircularWavyProgressIndicator(Modifier.padding(end = 16.dp).size(24.dp))
        else PageAction(Icons.Rounded.Refresh, "重新查找", onClick = { round++ })
    }) { padding ->
        val gutter = horizontalGutter()
        val side = phoneDp(8.dp)
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter - 8.dp, vertical = 8.dp), phoneHorizontal = 8.dp)) {
            item {
                SectionTitle(
                    when {
                        devices.isEmpty() && searching -> "正在局域网里查找…"
                        devices.isEmpty() -> "局域网里没有找到设备"
                        searching -> "在局域网里找到 ${devices.size} 台，仍在搜索"
                        else -> "在局域网里找到 ${devices.size} 台"
                    },
                    Modifier.padding(horizontal = 8.dp),
                )
            }
            itemsIndexed(devices, key = { _, d -> d.host }) { i, dev ->
                val added = drives.filter { it.type == DriveType.Smb && it.summary.contains(dev.host) }
                LibGroupItem(i, devices.size, Modifier.padding(horizontal = side)) {
                    FocusListRow(
                        title = dev.name ?: dev.host,
                        subtitle = listOfNotNull(dev.kind.label, dev.host, dev.dialect?.takeIf { !dev.smb1Only }, added.takeIf { it.isNotEmpty() }?.let { a -> "已添加" + a.joinToString("、") { "「${it.name}」" } }).joinToString("，"),
                        leading = { ListIcon(dev.kind.icon(), DriveType.Smb.iconColors()?.first, DriveType.Smb.iconColors()?.second) },
                        trailing = {
                            if (dev.smb1Only) TypeTag("仅 SMB1")
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
                        },
                        onClick = { if (dev.smb1Only) smb1 = dev else nav.open(DriveSmbLoginRoute(dev.host, name = dev.name)) },
                    )
                }
            }
            item {
                Column(Modifier.padding(horizontal = 8.dp)) {
                    SectionTitle("或者手动输入")
                    LibTextField(
                        address, { address = it; error = null },
                        label = { Text("地址") },
                        placeholder = { Text("smb://192.168.1.10/影视") },
                        singleLine = true,
                        isError = error != null,
                        supportingText = { Text(error ?: "IP 或主机名都行，也可以粘贴 Windows 的 \\\\NAS\\影视 写法；不写端口时用 445。") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { connectManual() }),
                        modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
                    )
                    Button(onClick = ::connectManual, enabled = address.isNotBlank(), modifier = Modifier.padding(top = 8.dp).then(if (tv) Modifier else Modifier.fillMaxWidth().widthIn(max = 640.dp).height(52.dp))) { Text("连接") }
                    TextButton(onClick = { help = !help }, modifier = Modifier.padding(top = 8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.HelpOutline, null)
                        Spacer(Modifier.width(6.dp))
                        Text("找不到设备？")
                    }
                    if (help) {
                        Text(
                            "确认 NAS 或电脑开启了文件共享（SMB），并且和这台设备连在同一个路由器下。访客 Wi-Fi 通常访问不到家里的设备。" +
                                "Windows 电脑需要在「网络和共享中心」里打开「网络发现」和「文件和打印机共享」。",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    smb1?.let { dev ->
        GlassAlertDialog(
            onDismissRequest = { smb1 = null },
            icon = { Icon(Icons.Rounded.GppMaybe, null) },
            title = { Text("这台设备只支持 SMB1") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${dev.name ?: dev.host} 只开放了 SMB1。SMB1 已经多年没有安全更新，Windows 和群晖默认都关掉了它。\n\n" +
                            "最好先到设备后台把 SMB 版本改成 SMB2 或更高。改不了的话，可以继续连接，但只建议在家里的网络里用。",
                    )
                    EncodingPicker(smb1Encoding) { smb1Encoding = it }
                    Text(
                        "SMB2 起文件名统一用 Unicode，不用选编码。继续连接会改用 SMB1 组件（jcifs-ng），" +
                            "445 不通时自动回落 139；这个位置会一直带着「SMB1」标签。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val d = smb1 ?: return@TextButton
                    smb1 = null
                    nav.open(DriveSmbLoginRoute(d.host, name = d.name, smb1 = true, encoding = smb1Encoding))
                }) { Text("仍然连接") }
            },
            dismissButton = { TextButton(onClick = { smb1 = null }) { Text("取消") } },
        )
    }
}

// ============================================================================================ 登录并选择共享

@Composable
fun DriveSmbLoginScreen(container: AppContainer, nav: Navigator, route: DriveSmbLoginRoute) {
    val repo = container.media.drives
    val scope = rememberCoroutineScope()
    var guest by rememberSaveable { mutableStateOf(false) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var domain by rememberSaveable { mutableStateOf("") }
    var domainOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<SmbServerInfo, List<SmbShare>>?>(null) }
    // S16「文件名编码」：只对 SMB1 设备显示
    var encoding by rememberSaveable { mutableStateOf(route.encoding.ifBlank { "UTF-8" }) }
    val selected = remember { mutableStateListOf<String>() }

    fun location() = SmbLocation(
        host = route.host,
        port = route.port,
        share = "",
        path = "",
        username = if (guest) "" else username.trim(),
        password = if (guest) "" else password,
        domain = domain.trim(),
        guest = guest,
        encoding = encoding,
        smb1 = route.smb1,
    )

    fun connect() {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { repo.connectSmb(location()) }
                .onSuccess { r ->
                    result = r
                    selected.clear()
                    val visible = r.second.filter { it.isDisk && !it.isSpecial }
                    if (route.share.isNotEmpty()) visible.firstOrNull { it.name.equals(route.share, true) }?.let { selected += it.name }
                    else if (visible.size == 1) selected += visible.first().name
                }
                .onFailure { e -> error = smbError(e) }
            busy = false
        }
    }

    fun add() {
        val r = result ?: return
        if (selected.isEmpty() || busy) return
        busy = true
        scope.launch {
            runCatching {
                val loc = location()
                if (route.path.isNotEmpty() && selected.size == 1) {
                    val l = loc.copy(share = selected.first(), path = route.path)
                    listOf(repo.add(DriveType.Smb, "${selected.first()}/${route.path.trim('/')}", "${route.host}，" + if (l.isGuest) "访客" else "用户 ${l.username}", DriveConfig.Smb.of(l), repo.smbInfo(r.first)))
                } else {
                    repo.addSmbShares(loc, selected.toList(), r.first, route.name ?: r.first.serverName)
                }
            }.onSuccess { ids ->
                if (ids.size == 1) {
                    nav.backToLibrary()
                    nav.open(DriveBrowseRoute(ids.first()))
                } else {
                    nav.backToLibrary()
                }
            }.onFailure { error = smbError(it) }
            busy = false
        }
    }

    // 设计稿 S16：电视上选设备后，账号可以用手机扫码填写，遥控器输入作为备选
    val tv = LocalIsTv.current
    val fillRoute = remember { SmbFillRoute() }
    var fillSession by remember { mutableStateOf<SmbFillSession?>(null) }
    if (tv) {
        DisposableEffect(Unit) {
            container.server.register(fillRoute)
            fillSession = fillRoute.start(route.host, route.name ?: route.host)
            onDispose {
                container.server.unregister(fillRoute)
                fillRoute.stop(fillSession)
            }
        }
        LaunchedEffect(fillSession) {
            val s = fillSession ?: return@LaunchedEffect
            while (true) {
                val creds = s.take()
                if (creds != null) {
                    guest = creds.guest
                    username = creds.username
                    password = creds.password
                    domain = creds.domain
                    if (creds.encoding.isNotBlank()) encoding = creds.encoding
                    connect()
                    break
                }
                delay(600)
            }
        }
    }

    LibraryPage(route.name ?: route.host, nav::back) { padding ->
        val gutter = horizontalGutter()
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp))) {
            item {
                Column(Modifier.widthIn(max = 640.dp)) {
                    val info = result?.first
                    // 手机（设计稿 `.c7-chip.glass`）：协商到的版本放进一枚玻璃胶囊
                    Row(
                        Modifier.phoneGlass(RoundedCornerShape(20.dp)).padding(start = phoneDp(12.dp), end = phoneDp(16.dp), top = phoneDp(10.dp), bottom = phoneDp(10.dp)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (info?.encrypted == true) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            (info?.let { it.dialect + if (it.encrypted) "，传输已加密" else "，未加密" } ?: "登录后显示协商到的版本") + "  " + route.host + if (route.port != SmbLocation.DEFAULT_PORT) ":${route.port}" else "",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (tv) {
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                            SegmentedButton(!guest, { guest = false; result = null }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("账号登录") }
                            SegmentedButton(guest, { guest = true; result = null }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("访客") }
                        }
                    } else {
                        GlassSegmented(listOf("账号登录", "访客"), if (guest) 1 else 0, { guest = it == 1; result = null }, Modifier.fillMaxWidth().padding(vertical = 14.dp), fill = true)
                    }
                    if (!guest) {
                        LibTextField(username, { username = it; error = null }, label = { Text("用户名") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        LibTextField(
                            password, { password = it; error = null }, label = { Text("密码") }, singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showPassword) "隐藏密码" else "显示密码") } },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { connect() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    TextButton(onClick = { domainOpen = !domainOpen }) {
                        Icon(if (domainOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                        Spacer(Modifier.width(6.dp))
                        Text("域 / 工作组：${domain.ifBlank { "WORKGROUP" }}，一般不用改")
                    }
                    if (domainOpen) {
                        LibTextField(domain, { domain = it }, label = { Text("域 / 工作组") }, placeholder = { Text("WORKGROUP") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    if (route.smb1) {
                        EncodingPicker(encoding) { encoding = it }
                        Text(
                            "这台设备只支持 SMB1。文件名出现乱码时可以换编码再连。",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (error != null) {
                        Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp))
                        if (route.smb1) {
                            Text(
                                "SMB1 连接失败时，优先确认设备后台的 SMB1 开关已打开、和手机在同一网段；" +
                                    "中文文件名乱码就换一个编码再连。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (tv && result == null) {
                        // 设计稿 S16：电视上账号由手机扫码填写，遥控器输入作为备选
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                QrCode(
                                    SmbFillRoute.qrUrl(LocalEndpoint.baseUrl(local = false), fillSession?.token.orEmpty()),
                                    Modifier.size(132.dp),
                                )
                                Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("用手机扫码填写", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "手机打开后输入账号密码，连接和列共享都由电视完成；遥控器输入作为备选。",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(SmbFillRoute.displayUrl(LocalEndpoint.baseUrl(local = false)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    if (result == null) {
                        Button(onClick = ::connect, enabled = !busy && (guest || username.isNotBlank()), modifier = Modifier.fillMaxWidth().padding(top = 8.dp).then(if (tv) Modifier else Modifier.height(52.dp))) {
                            if (busy) LoadingIndicator(Modifier.size(20.dp)) else Text("登录并列出共享")
                        }
                    }
                }
            }
            result?.let { (_, shares) ->
                val visible = shares.filter { it.isDisk && !it.isSpecial }
                item { SectionTitle("选择要添加的共享") }
                if (visible.isEmpty()) item { EmptyHint("这个账号看不到任何共享。换一个账号，或在 NAS 上给它分配共享的读取权限。") }
                itemsIndexed(visible, key = { _, s -> s.name }) { i, share ->
                    val checked = share.name in selected
                    LibGroupItem(i, visible.size) {
                        FocusListRow(
                            title = share.name,
                            subtitle = listOfNotNull(share.remark.ifBlank { null }, share.freeSpace?.let { "剩余 ${Fmt.size(it)}" }).joinToString("，").ifEmpty { null },
                            leading = { Checkbox(checked, null) },
                            selected = checked,
                            onClick = { if (checked) selected.remove(share.name) else selected.add(share.name) },
                        )
                    }
                }
                item {
                    Column {
                        Text("C$、IPC$ 这类以 $ 结尾的管理共享不显示。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                        Button(onClick = ::add, enabled = selected.isNotEmpty() && !busy, modifier = Modifier.widthIn(min = 200.dp)) {
                            Icon(Icons.Rounded.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (selected.isEmpty()) "选择共享" else "添加 ${selected.size} 个共享")
                        }
                    }
                }
            }
        }
    }
}

/** 错误说人话（S16「错误提示说人话」）。 */
fun smbError(e: Throwable): String {
    val me = e as? MediaException
    return when (me?.kind) {
        MediaErrorKind.Unauthorized -> "用户名或密码错误"
        MediaErrorKind.Forbidden -> "没有这个共享的读取权限，请在 NAS 上给这个账号分配权限"
        MediaErrorKind.NotFound -> "共享名不存在，检查一下拼写"
        MediaErrorKind.Timeout -> "连接超时：设备可能不在线，或者不在同一个网络里"
        MediaErrorKind.Network -> "连不上这台设备：确认它开着、开启了文件共享，并且和这台设备在同一个网络"
        MediaErrorKind.Unsupported -> me.message ?: "不支持"
        else -> e.message ?: "连接失败"
    }
}

// ============================================================================================ WebDAV / AList 表单

@Composable
fun DriveFormScreen(container: AppContainer, nav: Navigator, route: DriveFormRoute) {
    val repo = container.media.drives
    val type = runCatching { DriveType.valueOf(route.type) }.getOrDefault(DriveType.WebDav)
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var path by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var loaded by remember { mutableStateOf(route.editId == null) }

    LaunchedEffect(route.editId) {
        val id = route.editId ?: return@LaunchedEffect
        val d = repo.drive(id)
        when (val c = repo.config(id)) {
            is DriveConfig.WebDav -> { url = c.url; username = c.username; password = c.password }
            is DriveConfig.AList -> { url = c.server; path = c.path; username = c.username; password = c.password; token = c.token }
            else -> Unit
        }
        name = d?.name.orEmpty()
        loaded = true
    }

    fun normalizedUrl(): String {
        var u = url.trim()
        if (u.isEmpty()) return u
        if (!u.contains("://")) u = "http://$u"
        // 不写端口时用 5244（§4.9）：IP、主机名、mDNS 名字都一样；https 保持 443
        val parsed = runCatching { Uri.parse(u) }.getOrNull()
        if (parsed != null && parsed.port == -1 && parsed.scheme == "http" && type == DriveType.WebDav && !parsed.host.isNullOrBlank()) {
            u = u.replaceFirst(parsed.host!!, parsed.host + ":5244")
        }
        return u
    }

    fun config(): DriveConfig = when (type) {
        DriveType.AList -> DriveConfig.AList(normalizedUrl(), path.trim(), username.trim(), password, token.trim())
        else -> DriveConfig.WebDav(normalizedUrl(), username.trim(), password)
    }

    fun test(then: (() -> Unit)? = null) {
        if (testing) return
        testing = true
        result = null
        scope.launch {
            runCatching {
                when (val c = config()) {
                    is DriveConfig.AList -> repo.testAList(c)
                    is DriveConfig.WebDav -> repo.testWebDav(c)
                    else -> 0
                }
            }.onSuccess { n ->
                result = true to "连接成功，根目录有 $n 项"
                then?.invoke()
            }.onFailure { e ->
                val me = e as? MediaException
                result = false to when (me?.kind) {
                    MediaErrorKind.Unauthorized -> "认证失败（401）：用户名或密码不对"
                    MediaErrorKind.Forbidden -> "没有权限（403）"
                    MediaErrorKind.NotFound -> "地址不对（404）：WebDAV 要填到 /dav/ 这一级"
                    MediaErrorKind.Timeout -> "连接超时"
                    MediaErrorKind.Network -> "地址不通：${e.message ?: "连不上服务器"}"
                    else -> e.message ?: "连接失败"
                }
            }
            testing = false
        }
    }

    fun save() {
        val c = config()
        val host = runCatching { Uri.parse((c as? DriveConfig.WebDav)?.url ?: (c as DriveConfig.AList).server).authority }.getOrNull().orEmpty()
        val who = if (username.isBlank()) "匿名" else "用户 ${username.trim()}"
        val summary = "$host，$who"
        val finalName = name.trim().ifEmpty { host.ifEmpty { type.label } }
        scope.launch {
            val id = route.editId
            if (id != null) {
                repo.update(id, finalName, summary, c)
                repo.markOk(id)
                nav.back()
            } else {
                val newId = repo.add(type, finalName, summary, c, info = result?.second)
                nav.backToLibrary()
                nav.open(DriveBrowseRoute(newId))
            }
        }
    }

    val title = (if (route.editId != null) "编辑 " else "添加 ") + if (type == DriveType.AList) "AList 网盘" else "WebDAV"
    val tv = LocalIsTv.current
    LibraryPage(title, nav::back) { padding ->
        if (!loaded) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { LoadingIndicator() }
            return@LibraryPage
        }
        val gutter = horizontalGutter()
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp))) {
            item {
                Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(if (tv) 8.dp else 12.dp)) {
                    LibTextField(name, { name = it }, label = { Text("名称") }, placeholder = { Text(if (type == DriveType.AList) "AList 网盘" else "NAS 影音") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LibTextField(
                        url, { url = it; result = null }, label = { Text("服务器地址") }, singleLine = true,
                        placeholder = { Text(if (type == DriveType.AList) "http://192.168.1.10:5244" else "http://192.168.1.10:5244/dav/") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (type == DriveType.AList) {
                        LibTextField(path, { path = it; result = null }, label = { Text("起始目录（可不填）") }, placeholder = { Text("/阿里分享") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    LibTextField(username, { username = it; result = null }, label = { Text("用户名") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth())
                    LibTextField(
                        password, { password = it; result = null }, label = { Text("密码") }, singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = { IconButton(onClick = { showPassword = !showPassword }) { Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showPassword) "隐藏密码" else "显示密码") } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (type == DriveType.AList) {
                        LibTextField(token, { token = it; result = null }, label = { Text("令牌（可不填）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    Text(
                        if (type == DriveType.AList) "填了用户名和密码会自动登录拿令牌；只读分享的网盘全部留空。"
                        else "不写端口时用 5244。用户名和密码都留空，就按匿名访问，不发送认证信息。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    result?.let { (ok, text) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(ok)
                            Spacer(Modifier.width(8.dp))
                            Text(text, color = if (ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(onClick = { test() }, enabled = url.isNotBlank() && !testing) {
                            if (testing) LoadingIndicator(Modifier.size(20.dp)) else Icon(Icons.Rounded.NetworkCheck, null)
                            Spacer(Modifier.width(6.dp))
                            Text("测试连接")
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = nav::back) { Text("取消") }
                        Button(onClick = { if (result?.first == true) save() else test { save() } }, enabled = url.isNotBlank() && !testing) { Text("保存") }
                    }
                }
            }
        }
    }
}

/** S16「文件名编码」的选项。 */
private val SMB_ENCODINGS = listOf("UTF-8", "GBK", "GB18030", "Big5")

private fun encodingLabel(value: String): String = when (value.uppercase()) {
    "GBK" -> "GBK（简体中文旧设备）"
    "GB18030" -> "GB18030（兼容 GBK）"
    "BIG5" -> "Big5（繁体中文旧设备）"
    else -> "UTF-8"
}

@Composable
private fun EncodingPicker(value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("文件名编码", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Box {
            TextButton(onClick = { open = true }) {
                Text(encodingLabel(value))
                Icon(Icons.Rounded.ExpandMore, null)
            }
            DropdownMenu(open, { open = false }) {
                SMB_ENCODINGS.forEach { e ->
                    DropdownMenuItem(
                        text = { Text(encodingLabel(e)) },
                        trailingIcon = { if (e == value) Icon(Icons.Rounded.Lock, "当前") },
                        onClick = { open = false; onChange(e) },
                    )
                }
            }
        }
    }
}

/** 「Movies、Download 里有 23 个视频」：拉丁字母结尾才空一格。 */
private fun summaryText(buckets: List<String>, count: Int): String {
    if (buckets.isEmpty()) return "有 $count 个视频"
    val names = buckets.joinToString("、")
    val gap = if (names.last().code < 0x2E80) " " else ""
    return "$names${gap}里有 $count 个视频"
}
