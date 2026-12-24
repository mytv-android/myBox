package com.github.mytv.box.ui.vod

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.LocalFileAccess.StorageGrant
import com.github.mytv.box.ui.components.RequestTvFocus
import com.github.mytv.box.ui.theme.LocalIsTv

/** 现在的存储授权情况，[request] 发起还缺的那几项授权。 */
class StorageAccess(
    val grant: StorageGrant,
    /** 系统「应用信息 › 权限」里那一项（普通存储权限）还没授予。 */
    val permissionMissing: Boolean,
    /** 系统设置里没有「所有文件访问」开关时怎么授权；有开关、或者不缺这一项时为 null。 */
    val manualHint: String?,
    val request: () -> Unit,
) {
    val granted: Boolean get() = grant is StorageGrant.Granted

    /** 两边都齐了：按路径读写没问题，系统的应用信息里也显示已授予。 */
    val complete: Boolean get() = granted && !permissionMissing
}

/**
 * 存储授权的状态和入口。从系统设置、权限框回来后重新检查；[onGranted] 在从「读不了」变成「读得了」时调用一次。
 */
@Composable
fun rememberStorageAccess(onGranted: () -> Unit = {}): StorageAccess {
    val context = LocalContext.current
    var version by remember { mutableStateOf(0) }
    val grant = remember(version) { LocalFileAccess.storageGrant(context) }
    val missing = remember(version) { LocalFileAccess.missingPermissions(context).isNotEmpty() }
    val callback by rememberUpdatedState(onGranted)
    val request = rememberStorageAccessRequest { version++ }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) version++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var before by remember { mutableStateOf(grant is StorageGrant.Granted) }
    DisposableEffect(grant) {
        val now = grant is StorageGrant.Granted
        if (now && !before) callback()
        before = now
        onDispose {}
    }
    val hint = (grant as? StorageGrant.AllFiles)?.takeIf { !it.hasSwitchPage }?.let { allFilesManualHint(context) }
    return StorageAccess(grant, missing, hint) { request(grant) }
}

/** 系统设置里没有「所有文件访问」开关的设备（原版 Android TV 12 就没有）怎么授权。 */
fun allFilesManualHint(context: Context): String =
    "这台设备的系统设置里没有「所有文件访问」开关。应用信息的「权限」里如果也找不到，就在电脑上用 adb 连接这台设备，执行：\n" +
        LocalFileAccess.allFilesCommand(context)

/**
 * 发起 [StorageGrant] 对应的授权，返回有没有入口可走。
 *
 * Android 11 起按路径读写只认「所有文件访问」，但系统的「应用信息 › 权限」和一部分爬虫看的是普通存储权限：
 * 只开前者，应用信息里仍显示「未授予」。所以先弹一次普通权限框，再打开「所有文件访问」设置页，两边都授到。
 * Android 10 及以下只有普通权限框。用户选过「不再询问」时系统不会再弹框，改为打开应用信息页。
 *
 * 「所有文件访问」没有回调，靠回到前台后重新检查；[onResult] 在权限框关闭后调用。
 */
@Composable
fun rememberStorageAccessRequest(onResult: () -> Unit = {}): (StorageGrant) -> Boolean {
    val context = LocalContext.current
    val callback by rememberUpdatedState(onResult)
    // 权限框关掉之后还要不要接着打开「所有文件访问」；弹框期间界面可能重建
    var openAllFiles by rememberSaveable { mutableStateOf(false) }
    var askedAt by rememberSaveable { mutableStateOf(0L) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val thenAllFiles = openAllFiles
        openAllFiles = false
        callback()
        when {
            thenAllFiles -> openAllFilesSettings(context)
            result.isNotEmpty() && result.values.none { it } && neverAskAgain(context, result.keys, askedAt) -> openAppDetails(context)
        }
    }
    return remember(launcher) {
        { grant ->
            val missing = LocalFileAccess.missingPermissions(context)
            val allFiles = grant is StorageGrant.AllFiles && grant.intent != null
            when {
                missing.isNotEmpty() -> {
                    openAllFiles = allFiles
                    askedAt = SystemClock.elapsedRealtime()
                    launcher.launch(missing.toTypedArray())
                    true
                }
                allFiles -> openAllFilesSettings(context)
                else -> false
            }
        }
    }
}

private fun openAllFilesSettings(context: Context): Boolean {
    val opened = LocalFileAccess.allFilesSettingsIntent(context)?.let { runCatching { context.startActivity(it) }.isSuccess } ?: false
    if (!opened) Toast.makeText(context, "这台设备的系统设置里没有「所有文件访问」", Toast.LENGTH_LONG).show()
    return opened
}

private fun openAppDetails(context: Context) {
    if (runCatching { context.startActivity(LocalFileAccess.appDetailsIntent(context)) }.isSuccess) {
        Toast.makeText(context, "系统不再弹出权限框，请在「权限」里允许存储权限", Toast.LENGTH_LONG).show()
    }
}

/** 选过「不再询问」：系统不弹框、立刻返回拒绝。用户自己关掉权限框也没有 rationale，但不会这么快。 */
private fun neverAskAgain(context: Context, permissions: Set<String>, askedAt: Long): Boolean {
    val activity = context.findActivity() ?: return false
    return SystemClock.elapsedRealtime() - askedAt < 600 &&
        permissions.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** 设置行右侧的一句话状态。 */
fun storageAccessSummary(access: StorageAccess): String = when {
    access.complete -> "已授权"
    access.granted -> "可读写，应用信息里还没授予"
    access.grant is StorageGrant.PickerOnly -> "系统不支持按路径读取"
    else -> "未授权"
}

/** 首页的一次性提示：配置里有爬虫站点、而存储权限没给全。选「暂不」以后只在设置里能看到。 */
@Composable
fun StorageAccessPrompt(access: StorageAccess, onDismiss: () -> Unit) {
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.FolderOpen, null) },
        title = { Text(if (access.granted) "补上存储权限" else "授予存储权限") },
        text = {
            Text(
                if (access.granted) {
                    "「所有文件访问」已经打开，但系统应用信息里的存储权限还没授予，有的站点会检查它。"
                } else {
                    "网盘站点的登录信息、本机的 jar 和 py 爬虫、本机配置都放在共享存储里。没有权限时网盘站点不显示选集，本机爬虫加载失败。" +
                        when {
                            access.manualHint != null -> "\n\n" + access.manualHint
                            access.grant is StorageGrant.AllFiles -> "\n\n先允许存储权限，再在系统设置里打开 myBox 的「所有文件访问」。"
                            else -> ""
                        }
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { access.request(); onDismiss() }, Modifier.focusRequester(focus)) { Text("去授权") }
            if (tv) RequestTvFocus(focus, Unit)
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("暂不") } },
    )
}
