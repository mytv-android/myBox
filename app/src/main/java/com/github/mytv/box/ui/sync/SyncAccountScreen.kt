package com.github.mytv.box.ui.sync

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.github.mytv.box.ui.components.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.box.AppContainer
import com.github.mytv.box.sync.LocalNetworkAccess
import com.github.mytv.box.sync.SyncAccount
import com.github.mytv.box.sync.SyncBackendKind
import com.github.mytv.box.sync.SyncCredentials
import com.github.mytv.box.sync.extractRemoteId
import com.github.mytv.box.sync.normalizeDirectory
import com.github.mytv.box.sync.normalizeWebDavUrl
import com.github.mytv.box.ui.components.GlassFieldShape
import com.github.mytv.box.ui.components.glassFieldColors
import com.github.mytv.box.ui.navigation.Navigator
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.ui.vod.tvFocus
import kotlinx.coroutines.launch

/** WebDAV 服务商预设：地址和密码说明。 */
private enum class DavPreset(val label: String, val url: String, val help: String) {
    Jianguoyun("坚果云", "https://dav.jianguoyun.com/dav/", "坚果云要用「安全选项 › 第三方应用管理」里生成的应用密码，不是登录密码。"),
    Nas("NAS / Nextcloud", "https://", "群晖、Nextcloud、AList 等，填 WebDAV 的完整地址，如 https://nas.local:5006/。"),
    Other("其它", "", "WebDAV 服务器的完整地址。"),
}

/**
 * 填写同步账号（设计稿 S23）：WebDAV 填地址、用户名、密码和目录；Gist / Gitee 填令牌和可选的 ID。
 * 先「测试连接」，再「连接」：连接成功回到同步页，云端已经有数据时那里会问怎么合并。
 * [kind] 为空时先选同步方式。已经连着同一种后端时，地址、用户名这些带出来，密码和令牌要重新输入。
 */
@Composable
fun SyncAccountScreen(container: AppContainer, nav: Navigator, kind: String) {
    val backend = SyncBackendKind.of(kind)
    if (backend == null) {
        SyncScaffold("更换同步方式", nav::back) { SetupChooser(nav, intro = false) }
        return
    }
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val existing = state.account?.takeIf { it.backend == backend }
    val tv = LocalIsTv.current
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var url by rememberSaveable { mutableStateOf(existing?.url ?: DavPreset.Jianguoyun.url) }
    var preset by rememberSaveable { mutableStateOf(if (existing == null) DavPreset.Jianguoyun else presetOf(existing.url)) }
    var username by rememberSaveable { mutableStateOf(existing?.username.orEmpty()) }
    var directory by rememberSaveable { mutableStateOf(existing?.directory ?: SyncAccount.DEFAULT_DIRECTORY) }
    var remote by rememberSaveable { mutableStateOf(existing?.remoteId.orEmpty()) }
    // 密码和令牌不进 saveable（不写进系统保存的界面状态）
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var needsLanPermission by remember { mutableStateOf(false) }

    fun build(): Pair<SyncAccount, SyncCredentials>? = when (backend) {
        SyncBackendKind.WebDav -> {
            val u = normalizeWebDavUrl(url)
            when {
                u == null -> { result = false to "请填写完整的服务器地址，以 https:// 或 http:// 开头"; null }
                username.isBlank() -> { result = false to "请填写用户名"; null }
                password.isEmpty() -> { result = false to "请填写密码"; null }
                else -> SyncAccount(backend.id, url = u.toString(), username = username.trim(), directory = normalizeDirectory(directory)) to SyncCredentials(password = password)
            }
        }
        else -> {
            val t = token.trim()
            when {
                t.isEmpty() -> { result = false to "请填写访问令牌"; null }
                t.any(Char::isWhitespace) -> { result = false to "令牌里不能有空格"; null }
                else -> SyncAccount(backend.id, remoteId = extractRemoteId(remote)) to SyncCredentials(token = t)
            }
        }
    }

    // 连家里 NAS 时先要本地网络权限（Android 17 起）；拒了就说明原因、给去设置的按钮
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val requestLan = rememberLocalNetworkRequest { granted ->
        needsLanPermission = !granted
        val next = pending
        pending = null
        if (granted) next?.invoke() else result = false to "没有「本地网络」权限，连不上家里的 NAS。"
    }

    fun withLan(action: () -> Unit) {
        if (backend == SyncBackendKind.WebDav && LocalNetworkAccess.isLocalNetworkUrl(url) && !LocalNetworkAccess.isGranted(context)) {
            pending = action
            requestLan()
        } else {
            action()
        }
    }

    fun test() = withLan {
        val (account, credentials) = build() ?: return@withLan
        busy = "正在测试连接…"
        result = null
        scope.launch {
            result = sync.test(account, credentials).fold(
                { login -> true to "连接成功" + (login.takeIf(String::isNotBlank)?.let { "，账号 $it" } ?: "") },
                { e -> false to (e.message ?: "连接失败") },
            )
            busy = null
        }
    }

    fun connect() = withLan {
        val (account, credentials) = build() ?: return@withLan
        busy = "正在连接…"
        result = null
        scope.launch {
            val r = sync.connect(account, credentials)
            busy = null
            if (r.isSuccess) {
                password = ""
                token = ""
                nav.back()
            } else {
                result = false to (r.exceptionOrNull()?.message ?: "连接失败")
            }
        }
    }

    val title = when (backend) {
        SyncBackendKind.WebDav -> "WebDAV"
        SyncBackendKind.Gist -> "GitHub Gist"
        SyncBackendKind.Gitee -> "Gitee 代码片段"
    }
    SyncScaffold(title, nav::back) { _ ->
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (tv) PhoneHint { nav.replace(SyncTvSetupRoute) }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SyncBackendKind.entries.forEachIndexed { i, k ->
                    SegmentedButton(
                        selected = k == backend,
                        onClick = { if (k != backend) nav.replace(SyncAccountRoute(k.id)) },
                        shape = SegmentedButtonDefaults.itemShape(i, SyncBackendKind.entries.size),
                        modifier = Modifier.tvFocus(RoundedCornerShape(50)),
                    ) { Text(k.label) }
                }
            }
            if (backend == SyncBackendKind.WebDav) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DavPreset.entries.forEach { p ->
                        FilterChip(
                            selected = preset == p,
                            onClick = {
                                val current = url.trim()
                                if (current.isEmpty() || DavPreset.entries.any { it.url == current }) url = p.url
                                preset = p
                                result = null
                            },
                            label = { Text(p.label) },
                            modifier = Modifier.tvFocus(RoundedCornerShape(10.dp)),
                        )
                    }
                }
                TextField(
                    url, { url = it; result = null }, label = { Text("服务器地址") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                    supportingText = if (url.trim().startsWith("http://", ignoreCase = true)) {
                        { Text("这是 http 地址，密码会明文传输。能用 https 就用 https。", color = MaterialTheme.colorScheme.error) }
                    } else {
                        null
                    },
                    shape = GlassFieldShape, colors = glassFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    username, { username = it; result = null }, label = { Text("用户名") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), shape = GlassFieldShape, colors = glassFieldColors(),
                                                                                   modifier = Modifier.fillMaxWidth(),
                )
                SecretField(password, { password = it; result = null }, "密码", reveal) { reveal = !reveal }
                Text(preset.help + " 密码只加密保存在这台设备上，不会写进同步文件。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextField(
                    directory, { directory = it; result = null }, label = { Text("目录") }, singleLine = true,
                    supportingText = { Text("同步文件 mybox-sync.json 放在这个目录里，没有会自动建。") },
                    shape = GlassFieldShape, colors = glassFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                val gist = backend == SyncBackendKind.Gist
                SecretField(token, { token = it; result = null }, "访问令牌", reveal) { reveal = !reveal }
                Text(
                    if (gist) "需要 gist 权限。令牌只加密保存在这台设备上，不会写进同步文件。"
                    else "私人令牌需要 gists 权限。令牌只加密保存在这台设备上，不会写进同步文件。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!tv) {
                    TextButton(
                        onClick = {
                            runCatching {
                                uri.openUri(if (gist) "https://github.com/settings/tokens/new?scopes=gist&description=myBox" else "https://gitee.com/profile/personal_access_tokens")
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text(if (gist) "去 GitHub 生成令牌" else "去 Gitee 生成令牌")
                    }
                }
                TextField(
                    remote, { remote = it; result = null }, label = { Text(if (gist) "Gist ID（可选）" else "代码片段 ID（可选）") }, singleLine = true,
                    supportingText = { Text("留空会先找已有的 mybox-sync.json，找不到就新建一个私密的。也可以粘贴网址。") },
                    shape = GlassFieldShape, colors = glassFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            result?.let { (ok, text) -> ResultLine(ok, text) }
            if (needsLanPermission) {
                TextButton(onClick = { LocalNetworkAccess.openSettings(context) }, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    Text("去系统设置打开「附近的设备」权限")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { test() }, enabled = busy == null, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    if (busy == "正在测试连接…") LoadingIndicator(Modifier.size(20.dp)) else Icon(Icons.Rounded.NetworkCheck, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("测试连接")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = nav::back, modifier = Modifier.tvFocus(RoundedCornerShape(50))) { Text("取消") }
                Button(onClick = { connect() }, enabled = busy == null, modifier = Modifier.tvFocus(RoundedCornerShape(50))) {
                    if (busy == "正在连接…") {
                        LoadingIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(6.dp))
                    }
                    Text("连接")
                }
            }
            if (existing != null) {
                Text(
                    "换到别的位置后，这台设备按第一次连接处理：云端已经有数据时会先问怎么合并。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SecretField(value: String, onChange: (String) -> Unit, label: String, reveal: Boolean, onToggle: () -> Unit) {
    TextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onToggle) {
                Icon(if (reveal) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, if (reveal) "隐藏" else "显示")
            }
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        shape = GlassFieldShape, colors = glassFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun presetOf(url: String): DavPreset = when {
    url.contains("jianguoyun.com", ignoreCase = true) -> DavPreset.Jianguoyun
    LocalNetworkAccess.isLocalNetworkUrl(url) -> DavPreset.Nas
    else -> DavPreset.Other
}
