package com.github.mytv.box.ui.netdisk

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.netdisk.NetdiskAccount
import com.github.mytv.box.netdisk.NetdiskAuth
import com.github.mytv.box.netdisk.NetdiskDrive
import com.github.mytv.box.ui.components.AmbientScaffold
import com.github.mytv.box.ui.components.GlassAlertDialog
import com.github.mytv.box.ui.components.GlassPanel
import com.github.mytv.box.ui.components.PanelDivider
import com.github.mytv.box.ui.components.PanelRow
import com.github.mytv.box.ui.components.SectionTitle
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.theme.Space
import com.github.mytv.box.ui.theme.glass
import com.github.mytv.box.ui.vod.QrCode
import com.github.mytv.box.ui.vod.WidthClass
import com.github.mytv.box.ui.vod.tvFocus
import com.github.mytv.box.ui.vod.widthClass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 网盘与配置中心（参考 MarcoMovie 电视端 AccountPanel）：10 个网盘账号的扫码 / Cookie 登录、
 * 同步到全部源、网盘优先与搜索顺序。凭据只保存在本机（Android Keystore 加密）。
 */
@Composable
fun NetdiskScreen(container: AppContainer, back: () -> Unit) {
    val state by container.netdisk.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var login by remember { mutableStateOf<NetdiskDrive?>(null) }
    var cookie by remember { mutableStateOf<NetdiskDrive?>(null) }
    var picker by remember { mutableStateOf(false) }
    var order by remember { mutableStateOf<OrderKind?>(null) }
    var syncing by remember { mutableStateOf(false) }

    fun message(text: String) = scope.launch { snackbar.showSnackbar(text) }

    AmbientScaffold(
        title = "网盘与配置中心",
        subtitle = "扫码或填 Cookie 后，适配的网盘线路会读取新凭据",
        back = back,
        actions = {
            Text(
                "已登录 ${state.loggedIn.size}/${NetdiskDrive.ordered.size}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 16.dp),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val tv = LocalIsTv.current
        val columns = if (tv || widthClass() != WidthClass.Compact) 3 else 1
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding() + 4.dp,
                bottom = padding.calculateBottomPadding() + Space.Section,
            ),
        ) {
            item { SectionTitle("核心网盘账号区") }
            item {
                Text(
                    "支持跨源自动同步 · 点击卡片扫码，点「填 Cookie」手动填写；电视上聚焦卡片按菜单键也能填",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                )
            }
            val rows = NetdiskDrive.ordered.chunked(columns)
            items(rows.size) { index ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rows[index].forEach { drive ->
                        DriveCard(
                            drive = drive,
                            account = state.account(drive),
                            modifier = Modifier.weight(1f),
                            onClick = { if (drive.qrLogin) login = drive else cookie = drive },
                            onCookie = { cookie = drive },
                            onMenu = { cookie = drive },
                        )
                    }
                    repeat(columns - rows[index].size) { Spacer(Modifier.weight(1f)) }
                }
            }

            item { SectionTitle("全局顺序与同步工具区") }
            item {
                GlassPanel {
                    PanelRow(
                        "同步到全部源", icon = Icons.Rounded.CloudSync,
                        subtitle = "把已登录网盘的凭据写入各源读取的 TV/、Node 源目录与共享存储的 TVBox/ 目录",
                        value = if (syncing) "同步中…" else if (state.loggedIn.isEmpty()) "还没有登录" else "${state.loggedIn.size} 个网盘",
                        chevron = false,
                    ) {
                        if (syncing) return@PanelRow
                        if (state.loggedIn.isEmpty()) {
                            message("还没有登录任何网盘")
                            return@PanelRow
                        }
                        syncing = true
                        scope.launch {
                            val count = runCatching { container.netdisk.syncAll() }.getOrDefault(0)
                            syncing = false
                            snackbar.showSnackbar(if (count > 0) "已同步 $count 个网盘的凭据到全部源" else "同步失败，请稍后再试")
                        }
                    }
                    PanelDivider()
                    PanelRow(
                        "登录后自动同步", icon = Icons.Rounded.CloudSync,
                        subtitle = "登录成功时立即写入各源读取的目录；关闭后需要点上面的「同步到全部源」",
                        chevron = false,
                        trailing = {
                            Switch(
                                checked = state.syncOnSave,
                                onCheckedChange = { container.netdisk.setSyncOnSave(it) },
                            )
                        },
                    )
                    PanelDivider()
                    PanelRow(
                        "Cookie 凭据", icon = Icons.Rounded.Key,
                        subtitle = "查看登录状态，手动填写或清除某个网盘的 Cookie / token",
                        value = "${state.loggedIn.size}/${NetdiskDrive.ordered.size}",
                        onClick = { picker = true },
                    )
                    PanelDivider()
                    PanelRow(
                        "网盘优先顺序", icon = Icons.Rounded.Sort,
                        subtitle = state.order.joinToString(" › ") { it.title },
                        onClick = { order = OrderKind.Priority },
                    )
                    PanelDivider()
                    PanelRow(
                        "网盘搜索顺序", icon = Icons.Rounded.Search,
                        subtitle = state.searchOrder.joinToString(" › ") { it.title },
                        onClick = { order = OrderKind.Search },
                    )
                }
            }
            item {
                Text(
                    "凭据用本机 Android Keystore 加密保存，不进入备份、不上传；换设备或清除应用数据后需要重新登录。" +
                        "网盘线路能不能播仍取决于对应源是否适配该网盘。",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 18.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
                )
            }
        }
    }

    login?.let { drive ->
        LoginDialog(
            container = container,
            drive = drive,
            onDismiss = { login = null },
            onCookie = { login = null; cookie = drive },
            onDone = { text ->
                login = null
                message(text)
            },
        )
    }
    cookie?.let { drive ->
        CookieDialog(
            container = container,
            drive = drive,
            onDismiss = { cookie = null },
            onDone = { text ->
                cookie = null
                message(text)
            },
        )
    }
    if (picker) {
        CookiePickerDialog(
            container = container,
            onDismiss = { picker = false },
            onPick = { drive -> picker = false; cookie = drive },
        )
    }
    order?.let { kind ->
        OrderDialog(
            kind = kind,
            initial = if (kind == OrderKind.Priority) state.order else state.searchOrder,
            onDismiss = { order = null },
            onSave = { list ->
                if (kind == OrderKind.Priority) container.netdisk.setOrder(list) else container.netdisk.setSearchOrder(list)
                order = null
                message(if (kind == OrderKind.Priority) "网盘优先顺序已保存" else "网盘搜索顺序已保存")
            },
        )
    }
}

private enum class OrderKind(val title: String) {
    Priority("网盘优先顺序"),
    Search("网盘搜索顺序"),
}

@Composable
private fun DriveCard(
    drive: NetdiskDrive,
    account: NetdiskAccount,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onCookie: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    val title = if (drive.alias == drive.title) drive.title else "${drive.title} · ${drive.alias}"
    Column(
        modifier.fillMaxWidth()
            .glass(shape)
            .tvFocus(shape, 1.02f)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp && event.key == Key.Menu) {
                    onMenu()
                    true
                } else {
                    false
                }
            }
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp), fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (account.loggedIn) Icon(Icons.Rounded.CheckCircle, "已登录", Modifier.size(18.dp), tint = c.primary)
        }
        Spacer(Modifier.size(4.dp))
        Text(
            when {
                account.loggedIn -> "已配置 · 点击重新扫码"
                drive.qrLogin -> "未登录 · 点击扫码登录"
                else -> "未登录 · 点击填写 Cookie"
            },
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = if (account.loggedIn) c.primary else c.onSurfaceVariant,
            maxLines = 1,
        )
        Spacer(Modifier.size(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "填 Cookie",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                color = c.primary,
                modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)).clickable(onClick = onCookie).padding(vertical = 2.dp, horizontal = 4.dp),
            )
            if (account.loggedIn) {
                Spacer(Modifier.width(12.dp))
                Text(
                    "管理",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                    color = c.onSurfaceVariant,
                    modifier = Modifier.tvFocus(RoundedCornerShape(8.dp)).clickable(onClick = onCookie).padding(vertical = 2.dp, horizontal = 4.dp),
                )
            }
        }
    }
}

// --------------------------------------------------------------------------------------------- 扫码登录

@Composable
private fun LoginDialog(
    container: AppContainer,
    drive: NetdiskDrive,
    onDismiss: () -> Unit,
    onCookie: () -> Unit,
    onDone: (String) -> Unit,
) {
    val auth = container.netdiskAuth
    val context = LocalContext.current
    var session by remember(drive) { mutableStateOf<NetdiskAuth.QrSession?>(null) }
    var status by remember(drive) { mutableStateOf("正在获取二维码…") }
    var error by remember(drive) { mutableStateOf<String?>(null) }
    var saving by remember(drive) { mutableStateOf(false) }
    var generation by remember(drive) { mutableStateOf(0) }

    LaunchedEffect(drive, generation) {
        error = null
        session = null
        status = "正在获取二维码…"
        runCatching { auth.start(drive) }
            .onSuccess { session = it; status = "等待扫码" }
            .onFailure { error = it.message ?: "获取二维码失败" }
    }

    LaunchedEffect(session) {
        val current = session ?: return@LaunchedEffect
        while (true) {
            delay(2_000)
            val result = auth.poll(current)
            status = result.message.ifBlank { status }
            if (result.state == NetdiskAuth.State.Confirmed) {
                saving = true
                runCatching { container.netdisk.save(drive, result.credential) }
                    .onSuccess { saving = false; onDone("${drive.title} 登录成功") }
                    .onFailure { saving = false; error = it.message ?: "保存凭据失败" }
                return@LaunchedEffect
            }
            if (result.state == NetdiskAuth.State.Expired || result.state == NetdiskAuth.State.Error) return@LaunchedEffect
        }
    }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${drive.title} · 扫码登录") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                val current = session
                when {
                    error != null -> {
                        Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.size(8.dp))
                        Text("也可以点下方「改用 Cookie」手动填写。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    current == null -> {
                        LoadingIndicator()
                        Spacer(Modifier.size(8.dp))
                        Text(status, fontSize = 13.sp)
                    }
                    else -> {
                        QrCode(current.qrUrl, Modifier.size(220.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(6.dp))
                        Spacer(Modifier.size(10.dp))
                        Text(status, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (saving) {
                            Spacer(Modifier.size(8.dp))
                            Text("正在保存凭据…", fontSize = 12.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            val links = auth.appLinks(current)
                            if (links.isNotEmpty()) {
                                TextButton(onClick = { openFirst(context, links) }) { Text("打开 App") }
                            }
                            TextButton(onClick = { generation++ }) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("刷新")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = { TextButton(onClick = onCookie, enabled = !saving) { Text("改用 Cookie") } },
    )
}

private fun openFirst(context: Context, links: List<String>) {
    for (link in links) {
        val launched = runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        }.getOrDefault(false)
        if (launched) return
    }
}

// --------------------------------------------------------------------------------------------- Cookie

@Composable
private fun CookieDialog(
    container: AppContainer,
    drive: NetdiskDrive,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit,
) {
    val account = container.netdisk.state.value.account(drive)
    val scope = rememberCoroutineScope()
    var text by remember(drive) { mutableStateOf("") }
    var error by remember(drive) { mutableStateOf<String?>(null) }
    var busy by remember(drive) { mutableStateOf(false) }

    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${drive.title} · Cookie") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    account.let {
                        if (it.loggedIn) "当前已登录（${it.accountId}）。填入新的凭据会覆盖旧凭据，已保存的内容不会显示。"
                        else "还没有登录。"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.size(6.dp))
                Text(drive.cookieHint, fontSize = 13.sp)
                Spacer(Modifier.size(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("粘贴 Cookie 或 token") },
                    isError = error != null,
                    supportingText = error?.let { { Text(it) } },
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    "要清空已保存的凭据，点下方「清除凭据」。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && text.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        runCatching { container.netdisk.save(drive, text) }
                            .onSuccess { busy = false; onDone("${drive.title} 凭据已保存") }
                            .onFailure { busy = false; error = it.message ?: "保存失败" }
                    }
                },
            ) { Text(if (busy) "保存中…" else "保存") }
        },
        dismissButton = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (account.loggedIn) {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                container.netdisk.clear(drive)
                                busy = false
                                onDone("已清除 ${drive.title} 的凭据")
                            }
                        },
                    ) { Text("清除凭据", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        },
    )
}

@Composable
private fun CookiePickerDialog(
    container: AppContainer,
    onDismiss: () -> Unit,
    onPick: (NetdiskDrive) -> Unit,
) {
    val state by container.netdisk.state.collectAsStateWithLifecycle()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cookie 凭据") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                NetdiskDrive.ordered.forEach { drive ->
                    val account = state.account(drive)
                    PanelRow(
                        drive.title,
                        subtitle = if (account.loggedIn) "已登录 · ${account.accountId}" else "未登录",
                        value = if (account.loggedIn) "已配置" else null,
                        onClick = { onPick(drive) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun OrderDialog(
    kind: OrderKind,
    initial: List<NetdiskDrive>,
    onDismiss: () -> Unit,
    onSave: (List<NetdiskDrive>) -> Unit,
) {
    var order by remember(kind) { mutableStateOf(initial) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(kind.title) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "排在前面的网盘优先。用上下按钮调整，保存后立即生效。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                order.forEachIndexed { index, drive ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}. ${drive.title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(
                            enabled = index > 0,
                            onClick = { order = move(order, index, index - 1) },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Icon(Icons.Rounded.ArrowUpward, "上移") }
                        IconButton(
                            enabled = index < order.lastIndex,
                            onClick = { order = move(order, index, index + 1) },
                            modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                        ) { Icon(Icons.Rounded.ArrowDownward, "下移") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(order) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun move(list: List<NetdiskDrive>, from: Int, to: Int): List<NetdiskDrive> =
    list.toMutableList().apply { add(to, removeAt(from)) }
