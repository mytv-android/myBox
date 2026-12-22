package com.github.mytv.box.ui.vod

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.ui.components.RequestTvFocus
import com.github.mytv.box.ui.theme.LocalIsTv
import com.github.mytv.box.tvbox.LocalFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 发起 [grant] 对应的授权：跳系统设置的「所有文件访问」，或弹系统的存储权限框。
 * 没有可用的入口（这台设备没有那个设置页）时什么都不做并返回 false。
 * 「所有文件访问」没有回调，授权结果靠回到前台后 [LocalPathStatus] 重新检查。
 */
@Composable
fun rememberStorageAccessRequest(onGranted: () -> Unit = {}): (LocalFileAccess.StorageGrant) -> Boolean {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) onGranted() }
    return remember(permission) {
        { grant ->
            when (grant) {
                is LocalFileAccess.StorageGrant.StoragePermission -> {
                    permission.launch(grant.permission)
                    true
                }
                is LocalFileAccess.StorageGrant.AllFiles -> grant.intent?.let { runCatching { context.startActivity(it) }.isSuccess } ?: false
                else -> false
            }
        }
    }
}

/** 手填的本机路径此刻的读取状态和它需要的授权。 */
data class LocalPathCheck(
    val probe: LocalFileAccess.Probe,
    val grant: LocalFileAccess.StorageGrant?,
)

/**
 * 检查手填的本机路径现在读不读得了（`/storage/emulated/0/TV/live.m3u`、`file://…`）。
 * 不是本机路径时一直是 null。回到前台时（从系统设置授权回来）会重新检查。
 */
@Composable
fun rememberLocalPathCheck(address: String): LocalPathCheck? {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateAsState()
    var check by remember(address) { mutableStateOf<LocalPathCheck?>(null) }
    LaunchedEffect(address, resumed) {
        if (resumed != Lifecycle.State.RESUMED || LocalFiles.pathOf(address) == null) return@LaunchedEffect
        check = withContext(Dispatchers.IO) {
            val probe = LocalFileAccess.probe(context, address) ?: return@withContext null
            LocalPathCheck(probe, if (probe == LocalFileAccess.Probe.READABLE) null else LocalFileAccess.storageGrant(context))
        }
    }
    return check
}

/**
 * 盯着一个因为缺读取授权而读不了的本机路径：用户去系统设置授权、回来后它变得读得了，就调用 [onReadable]
 * （通常是自动重试一次）。不是本机路径，或者一直读不了时不做任何事。
 *
 * 授权之后文件其实不在那个位置时，默认不调用；[whenMissing] 为 true 时也调用，加载出错的页面据此把
 * 「没有读取权限」换成「文件不存在」——不然用户授权回来看到的还是一句「没有读取权限」。
 */
@Composable
fun RetryWhenReadable(address: String, whenMissing: Boolean = false, onReadable: () -> Unit) {
    val check = rememberLocalPathCheck(address)
    var before by remember(address) { mutableStateOf<LocalFileAccess.Probe?>(null) }
    LaunchedEffect(check) {
        val probe = check?.probe
        val noLongerDenied = probe == LocalFileAccess.Probe.READABLE || (whenMissing && probe == LocalFileAccess.Probe.MISSING_FILE)
        if (before == LocalFileAccess.Probe.NEED_ACCESS && noLongerDenied) onReadable()
        check?.let { before = it.probe }
    }
}

/**
 * 手填本机路径时的读取状态和授权入口（直播地址、配置地址共用）：读得了打一个勾；文件不在提示改路径；
 * 缺「所有文件访问」或存储权限时给出按钮。刚从系统设置授权回来（路径变得读得了）时调用 [onReadable]，
 * 调用方据此自动重试。[prominent] 时授权按钮做成通栏的主按钮（加载出错页用它）；
 * [autoFocus] 时电视上焦点直接落在授权按钮上（遥控器按确定就去授权；输入页不要开，会抢走输入框的焦点）。
 */
@Composable
fun LocalPathStatus(
    address: String,
    modifier: Modifier = Modifier,
    prominent: Boolean = false,
    /** 授权回来后会自动发生什么，写进提示里，例如「自动重试」。 */
    afterGrant: String = "自动重新检查",
    onReadable: (() -> Unit)? = null,
    /** 授权之后发现文件其实不在那个位置时也调用 [onReadable]（加载出错的页面用它把原因换成「文件不存在」）。 */
    refreshWhenMissing: Boolean = false,
    autoFocus: Boolean = false,
) {
    val tv = LocalIsTv.current
    val current = rememberLocalPathCheck(address) ?: return
    if (onReadable != null) RetryWhenReadable(address, refreshWhenMissing, onReadable)
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        when (current.probe) {
            LocalFileAccess.Probe.READABLE -> StatusLine(Icons.Rounded.CheckCircle, "已能读取这个文件", c.primary)
            LocalFileAccess.Probe.MISSING_FILE -> StatusLine(Icons.Rounded.ErrorOutline, "没有找到这个文件，请检查路径和文件名", c.onSurfaceVariant)
            LocalFileAccess.Probe.NEED_ACCESS -> when (val grant = current.grant) {
                is LocalFileAccess.StorageGrant.AllFiles -> {
                    val request = rememberStorageAccessRequest()
                    val action = remember { FocusRequester() }
                    if (grant.intent != null && autoFocus) RequestTvFocus(action, address)
                    StatusLine(Icons.Rounded.FolderOpen, "按路径读本机文件需要「所有文件访问」授权", c.onSurfaceVariant)
                    if (grant.intent != null) {
                        ActionButton("打开「所有文件访问」", prominent, Modifier.focusRequester(action)) { request(grant) }
                        StatusNote(
                            (if (tv) "在系统设置的列表里找到 myBox 并打开" else "在系统设置里允许 myBox 访问所有文件") + "，回到 myBox 后会$afterGrant。",
                        )
                    } else {
                        StatusNote("这台设备的系统设置里没有「所有文件访问」这一项，没法按路径读取。")
                    }
                }
                is LocalFileAccess.StorageGrant.StoragePermission -> {
                    val request = rememberStorageAccessRequest()
                    val action = remember { FocusRequester() }
                    if (autoFocus) RequestTvFocus(action, address)
                    StatusLine(Icons.Rounded.FolderOpen, "读本机文件需要存储权限", c.onSurfaceVariant)
                    ActionButton("授予存储权限", prominent, Modifier.focusRequester(action)) { request(grant) }
                }
                LocalFileAccess.StorageGrant.PickerOnly ->
                    StatusLine(Icons.Rounded.FolderOpen, "这台设备的系统不允许按路径读取这类文件，请用「选择本机文件」", c.onSurfaceVariant)
                // 已经有「所有文件访问」还是读不了：系统另外保护的位置，比如别的应用的 Android/data 目录
                else -> StatusLine(Icons.Rounded.ErrorOutline, "系统不允许读取这个位置（比如其它应用的数据目录）", c.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StatusLine(icon: ImageVector, text: String, tint: Color) {
    val style = MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Spacer(Modifier.width(8.dp))
        Text(text, style = style, color = tint)
    }
}

@Composable
private fun StatusNote(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 26.dp),
    )
}

@Composable
private fun ActionButton(label: String, prominent: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tv = LocalIsTv.current
    if (prominent) {
        Button(
            onClick,
            modifier = modifier.fillMaxWidth().padding(top = 12.dp).height(if (tv) 52.dp else 56.dp).tvFocus(RoundedCornerShape(50)),
        ) {
            Icon(Icons.Rounded.FolderOpen, null)
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
        }
    } else {
        TextButton(onClick, modifier = modifier.padding(start = 10.dp).then(if (tv) Modifier.tvFocus(RoundedCornerShape(50)) else Modifier)) { Text(label) }
    }
}
