package com.github.mytv.box.ui.library.emby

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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.PageAction
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton

import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.box.AppContainer
import com.github.mytv.box.media.emby.EmbyConnector
import com.github.mytv.box.media.emby.EmbyServer
import com.github.mytv.box.media.emby.EmbyUser
import com.github.mytv.box.media.emby.QuickConnectState
import com.github.mytv.box.media.emby.ServerKind
import com.github.mytv.box.ui.library.EmbyLoginRoute
import com.github.mytv.box.ui.library.common.Fmt
import com.github.mytv.box.ui.library.common.FocusBox
import com.github.mytv.box.ui.library.common.FocusListRow
import com.github.mytv.box.ui.library.common.LetterAvatar
import com.github.mytv.box.ui.library.common.GlassSegmented
import com.github.mytv.box.ui.library.common.LibGroupItem
import com.github.mytv.box.ui.library.common.LibTextField
import com.github.mytv.box.ui.library.common.LibraryPage
import com.github.mytv.box.ui.library.common.SectionTitle
import com.github.mytv.box.ui.library.common.horizontalGutter
import com.github.mytv.box.ui.library.common.pageInset
import com.github.mytv.box.ui.library.common.pagePadding
import com.github.mytv.box.ui.library.common.phoneDp
import com.github.mytv.box.ui.library.common.phoneGlass
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.Navigator
import kotlinx.coroutines.launch

/** 回到媒体库首页（登录、添加位置完成后）。 */
fun Navigator.backToLibrary() {
    while (backStack.size > 1 && backStack.last() != LibraryRoute) backStack.removeAt(backStack.lastIndex)
    if (backStack.last() != LibraryRoute) backStack.add(LibraryRoute)
}

fun EmbyServer.toLoginRoute() = EmbyLoginRoute(baseUrl, id, name, kind.name, version, localAddress)

fun EmbyLoginRoute.toServer() = EmbyServer(serverId, name, baseUrl, runCatching { ServerKind.valueOf(kind) }.getOrDefault(ServerKind.Jellyfin), version, localAddress)

private fun hostOf(url: String) = url.substringAfter("://").trimEnd('/')

/** S15「添加服务器」：进入即在局域网里找，找不到再手动输入。 */
@Composable
fun EmbyAddServerScreen(container: AppContainer, nav: Navigator) {
    val repo = container.media.emby
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(true) }
    var found by remember { mutableStateOf<List<EmbyServer>>(emptyList()) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        searching = true
        found = (found + runCatching { repo.discover(3000) }.getOrDefault(emptyList())).distinctBy { it.id.ifEmpty { it.baseUrl } }
        searching = false
    }
    val accounts by repo.accounts.collectAsState(initial = emptyList())
    var address by rememberSaveable { mutableStateOf("") }
    var probing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun connect() {
        if (address.isBlank() || probing) return
        probing = true
        error = null
        scope.launch {
            runCatching { repo.probe(address) }
                .onSuccess { nav.open(it.toLoginRoute()) }
                .onFailure { error = it.message ?: "连接失败" }
            probing = false
        }
    }

    val tv = LocalIsTv.current
    LibraryPage("添加媒体服务器", onBack = nav::back, subtitle = if (tv) null else "Emby 和 Jellyfin 都可以", actions = {
        if (searching) CircularWavyProgressIndicator(Modifier.padding(end = 16.dp).size(24.dp))
        else PageAction(Icons.Rounded.Refresh, "重新查找", onClick = { round++ })
    }) { padding ->
        val gutter = horizontalGutter()
        val badge = if (tv) 36 else 44
        LazyColumn(Modifier.fillMaxSize().pageInset(padding), contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 8.dp))) {
            item {
                SectionTitle(if (searching && found.isEmpty()) "正在局域网里查找…" else if (found.isEmpty()) "局域网里没有找到服务器" else "局域网里找到 ${found.size} 台")
            }
            itemsIndexed(found, key = { _, s -> s.id.ifEmpty { s.baseUrl } }) { i, s ->
                LibGroupItem(i, found.size) {
                    FocusListRow(
                        title = s.name.ifBlank { hostOf(s.baseUrl) },
                        subtitle = "${hostOf(s.baseUrl)}，${s.kind.name} ${s.version}",
                        leading = { ServerBadge(s.kind, size = badge) },
                        trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                        onClick = { nav.open(s.toLoginRoute()) },
                    )
                }
            }
            item {
                SectionTitle("手动输入地址", Modifier.padding(top = phoneDp(14.dp)))
                LibTextField(
                    value = address,
                    onValueChange = { address = it; error = null },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://emby.example.com") },
                    leadingIcon = { Icon(Icons.Rounded.Dns, null) },
                    singleLine = true,
                    isError = error != null,
                    supportingText = { Text(error ?: "http 或 https 都可以，不写端口时用 8096") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { connect() }),
                    modifier = Modifier.fillMaxWidth().widthIn(max = 640.dp),
                )
                Button(
                    onClick = ::connect, enabled = address.isNotBlank() && !probing,
                    modifier = Modifier.padding(top = 8.dp).then(if (tv) Modifier else Modifier.fillMaxWidth().widthIn(max = 640.dp).height(52.dp)),
                ) {
                    if (probing) LoadingIndicator(Modifier.size(20.dp)) else Text("连接")
                }
            }
            if (accounts.isNotEmpty()) {
                item { SectionTitle("已添加", Modifier.padding(top = phoneDp(14.dp))) }
                itemsIndexed(accounts, key = { _, a -> "a" + a.id }) { i, a ->
                    LibGroupItem(i, accounts.size) {
                        FocusListRow(
                            title = a.server.name,
                            subtitle = "以「${a.userName}」登录，" + if (a.lastError != null) "上次连接失败：${a.lastError}" else "${Fmt.relative(a.lastSyncAt)} 同步",
                            leading = { ServerBadge(a.server.kind, size = badge) },
                            onClick = { scope.launch { repo.select(a.id); nav.backToLibrary() } },
                        )
                    }
                }
            }
        }
    }
}

/** S15「登录」：公开用户头像、密码登录、快速连接（只有 Jellyfin 且服务器开启时才有）。 */
@Composable
fun EmbyLoginScreen(container: AppContainer, nav: Navigator, route: EmbyLoginRoute) {
    val repo = container.media.emby
    val server = remember(route) { route.toServer() }
    val scope = rememberCoroutineScope()
    val connector by produceState<EmbyConnector?>(null) { value = repo.connector() }
    val users by produceState<List<EmbyUser>>(emptyList(), server) { value = runCatching { repo.connector().publicUsers(server) }.getOrDefault(emptyList()) }
    val quickConnect by produceState(false, server) {
        value = server.isJellyfin && runCatching { repo.connector().isQuickConnectEnabled(server) }.getOrDefault(false)
    }
    var mode by rememberSaveable { mutableStateOf(0) }
    // 设计稿 S02：服务器支持快速连接时默认走快速连接，密码只是兜底
    var modePicked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(quickConnect) {
        if (quickConnect && !modePicked) mode = 1
    }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    // S15「保持登录」：默认勾选；取消后令牌仍保存，但本次会话结束（进程重启）不再自动进入
    var keepLogin by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun login() {
        if (username.isBlank() || busy) return
        busy = true
        error = null
        scope.launch {
            runCatching { repo.connector().login(server, username.trim(), password) }
                .onSuccess { session ->
                    repo.save(session, keepLogin = keepLogin)
                    nav.backToLibrary()
                }
                .onFailure { error = it.message ?: "登录失败" }
            busy = false
        }
    }

    val tv = LocalIsTv.current
    LibraryPage("登录", onBack = nav::back) { padding ->
        val gutter = horizontalGutter()
        LazyColumn(
            Modifier.fillMaxSize().pageInset(padding),
            contentPadding = pagePadding(padding, PaddingValues(horizontal = gutter, vertical = 12.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                // 手机（设计稿 `.c7-id`）：服务器图标 88 dp、名字 30 sp 居中放大
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                    ServerBadge(server.kind, size = if (tv) 56 else 88)
                    Spacer(Modifier.height(if (tv) 8.dp else 14.dp))
                    Text(
                        server.name,
                        style = if (tv) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleLarge.copy(fontSize = 30.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        "${server.kind.name} ${server.version}，${hostOf(server.baseUrl)}",
                        style = if (tv) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }
            if (users.isNotEmpty() && mode == 0) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(users, key = { it.id }) { u ->
                            val image = connector?.userImageUrl(server, u)
                            UserChip(u.name, image, selected = username == u.name) { username = u.name; password = "" }
                        }
                        item { UserChip("其他", null, selected = false, icon = true) { username = "" } }
                    }
                }
            }
            item {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                    if (quickConnect) {
                        if (tv) {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                SegmentedButton(mode == 0, { modePicked = true; mode = 0 }, SegmentedButtonDefaults.itemShape(0, 2), icon = { Icon(Icons.Rounded.Password, null) }) { Text("密码") }
                                SegmentedButton(mode == 1, { modePicked = true; mode = 1 }, SegmentedButtonDefaults.itemShape(1, 2), icon = { Icon(Icons.Rounded.QrCode2, null) }) { Text("快速连接") }
                            }
                        } else {
                            GlassSegmented(
                                listOf("密码", "快速连接"), mode, { modePicked = true; mode = it },
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                                icons = listOf(Icons.Rounded.Password, Icons.Rounded.QrCode2), fill = true,
                            )
                        }
                    }
                    // 手机：表单放进一张 32 dp 圆角的玻璃面板
                    Column(Modifier.fillMaxWidth().phoneGlass(RoundedCornerShape(32.dp)).padding(phoneDp(20.dp))) {
                    if (mode == 0) {
                        LibTextField(
                            username, { username = it; error = null }, label = { Text("用户名") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(if (tv) 8.dp else 14.dp))
                        LibTextField(
                            password, { password = it; error = null }, label = { Text("密码") }, singleLine = true,
                            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassword = !showPassword }) {
                                    Icon(if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (showPassword) "隐藏密码" else "显示密码")
                                }
                            },
                            isError = error != null,
                            supportingText = { Text(error ?: "没有密码的账号留空") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { login() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) {
                            Checkbox(checked = keepLogin, onCheckedChange = { keepLogin = it })
                            Text("保持登录", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (keepLogin) "下次打开直接进入" else "本次会话后需要重新登录（令牌仍保存在这台设备）",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = ::login, enabled = username.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).then(if (tv) Modifier else Modifier.height(52.dp))) {
                            if (busy) LoadingIndicator(Modifier.size(20.dp)) else Text("登录")
                        }
                    } else {
                        QuickConnectPanel(container, server, nav)
                    }
                    }
                    Text(
                        "这台设备会以「${repo.deviceName()}」出现在服务器的设备列表里",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = if (tv) null else TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp).then(if (tv) Modifier else Modifier.fillMaxWidth().padding(horizontal = 16.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun UserChip(name: String, image: String?, selected: Boolean, icon: Boolean = false, onClick: () -> Unit) {
    // 名字也能点（触屏）；遥控器的焦点只停在头像上
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(72.dp)
            .focusProperties { canFocus = false }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
    ) {
        FocusBox(onClick = onClick, shape = CircleShape) {
            val ring = if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, CircleShape).padding(5.dp) else Modifier.padding(5.dp)
            Box(ring) {
                if (icon) {
                    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.PersonAdd, null) }
                } else {
                    LetterAvatar(name.take(1), size = 56.dp, image = image, container = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.primaryContainer)
                }
            }
        }
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, modifier = Modifier.padding(top = 4.dp), color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
    }
}

/** 快速连接：6 位码分两组显示；授权后自动登录进入媒体库。 */
@Composable
private fun QuickConnectPanel(container: AppContainer, server: EmbyServer, nav: Navigator) {
    val repo = container.media.emby
    var state by remember { mutableStateOf<QuickConnectState?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableStateOf(0) }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(round) {
        error = null
        state = null
        val connector = repo.connector()
        runCatching {
            val s = connector.initiateQuickConnect(server)
            state = s
            val session = connector.awaitQuickConnect(server, s)
            if (session == null) {
                error = "等太久了，换一个码再试"
            } else {
                repo.save(session)
                nav.backToLibrary()
            }
        }.onFailure { error = it.message ?: "快速连接失败" }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("快速连接代码", style = MaterialTheme.typography.titleSmall)
        val code = state?.code.orEmpty()
        val tv = LocalIsTv.current
        Box(Modifier.height(if (tv) 72.dp else 96.dp), contentAlignment = Alignment.Center) {
            if (code.isEmpty() && error == null) {
                LoadingIndicator()
            } else if (!tv && code.isNotEmpty()) {
                // 手机（设计稿 `.qc-code`）：每位数字一个 46 × 68 的圆角格，三位一组
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    code.forEachIndexed { i, ch ->
                        Box(
                            Modifier.size(46.dp, 68.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .55f), RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(ch.toString(), fontSize = 34.sp, fontWeight = FontWeight.SemiBold) }
                        if (i == 2 && code.length > 3) Spacer(Modifier.width(6.dp))
                    }
                }
            } else {
                Text(code.chunked(3).joinToString("  "), fontFamily = FontFamily.Monospace, fontSize = 40.sp, style = MaterialTheme.typography.displaySmall)
            }
        }
        Text(
            error ?: "在已登录的 Jellyfin 里打开「快速连接」，输入这 6 位数字。",
            color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (error == null && code.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                CircularWavyProgressIndicator(Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("等待授权", style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(code)) }, enabled = code.isNotEmpty()) {
                Icon(Icons.Rounded.ContentCopy, null)
                Spacer(Modifier.width(6.dp))
                Text("复制代码")
            }
            OutlinedButton(onClick = { round++ }) {
                Icon(Icons.Rounded.Refresh, null)
                Spacer(Modifier.width(6.dp))
                Text("换一个")
            }
        }
    }
}
