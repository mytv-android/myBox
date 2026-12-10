package com.github.mytv.box.ui.feedback

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.diag.ConfigSummary
import com.github.mytv.box.diag.CrashEnvironment
import com.github.mytv.box.diag.CrashReport
import com.github.mytv.box.diag.CrashReportText
import com.github.mytv.box.diag.CrashReporter
import com.github.mytv.box.diag.DeviceSummary
import com.github.mytv.box.diag.DiagnosticInputs
import com.github.mytv.box.diag.SpeedSummary
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.vod.SiteKind
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.Locale

/**
 * 崩溃报告的读写都在本机文件里，没有可观察的数据源：删除、新写入后把这个数加一，
 * 反馈页和报告页按它重新读取。
 */
object CrashReportsBus {
    val version = MutableStateFlow(0)

    fun changed() {
        version.value = version.value + 1
    }
}

/** 复制到剪贴板（超长的报告先裁一裁，见 [clipboardSafe]）。成功返回 true。 */
fun copyToClipboard(context: Context, label: String, text: String, toast: String? = "已复制"): Boolean {
    val ok = runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, clipboardSafe(text)))
    }.isSuccess
    if (toast != null) Toast.makeText(context, if (ok) toast else "复制失败，可以用「分享」发出去", Toast.LENGTH_SHORT).show()
    return ok
}

/** 用浏览器打开；没有能打开网页的应用时返回 false。 */
fun openUrl(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

/** 先复制报告再打开 GitHub 新建 issue 的页面（报告正文不进网址，用户自己粘贴）。 */
fun reportOnGitHub(context: Context, report: CrashReport) {
    val copied = copyToClipboard(context, "myBox 崩溃报告", report.text, toast = null)
    val opened = openUrl(context, CrashReportText.issueUrl(report.issueTitle(), hasReport = true))
    val msg = when {
        opened && copied -> "报告已复制，在 GitHub 页面粘贴到正文"
        opened -> "复制失败：可以先用「分享」把报告存下来，再粘贴到 GitHub"
        copied -> "这台设备没有可以打开网页的应用；报告已复制"
        else -> "这台设备没有可以打开网页的应用"
    }
    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
}

/** 没有崩溃时「到 GitHub 提问」：标题只有环境摘要。 */
fun askOnGitHub(context: Context) {
    val title = CrashReportText.issueTitle(CrashEnvironment.current().line())
    if (!openUrl(context, CrashReportText.issueUrl(title, hasReport = false))) {
        Toast.makeText(context, "这台设备没有可以打开网页的应用", Toast.LENGTH_SHORT).show()
    }
}

/** 分享用的临时文件放在 `cache/feedback/`（见 res/xml/file_paths.xml），每次分享前清掉旧的。 */
fun writeShareFile(context: Context, name: String, bytes: ByteArray): Uri {
    val dir = File(context.cacheDir, "feedback").apply { mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    val file = File(dir, name)
    file.writeBytes(bytes)
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

/** 调起系统分享。返回 false 表示没有能接收的应用。 */
fun shareFile(context: Context, uri: Uri, mime: String, title: String): Boolean {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newRawUri(title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return try {
        context.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** 写到用户在系统文件选择器（SAF）里选的位置。 */
fun writeToUri(context: Context, uri: Uri, bytes: ByteArray) {
    val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("打不开这个位置")
    out.use { it.write(bytes) }
}

/** 界面模式：电视 / 平板 / 手机。 */
fun deviceKind(context: Context, tv: Boolean): String = when {
    tv -> "电视"
    context.resources.configuration.smallestScreenWidthDp >= 600 -> "平板"
    else -> "手机"
}

/** 收集诊断包各项的原始内容（在 IO 线程调用）。 */
fun collectDiagnostics(context: Context, container: AppContainer, tv: Boolean): DiagnosticInputs {
    val cfg = context.resources.configuration
    val memory = runCatching {
        val am = context.getSystemService(ActivityManager::class.java)
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        String.format(Locale.ROOT, "%.1f GB", info.totalMem / 1024.0 / 1024 / 1024) + (if (am.isLowRamDevice) "（低内存设备）" else "")
    }.getOrNull()
    val device = DeviceSummary.build(
        CrashEnvironment.current(),
        abis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        extras = listOfNotNull(
            "界面" to deviceKind(context, tv),
            "屏幕" to "${cfg.screenWidthDp} × ${cfg.screenHeightDp} dp，密度 ${context.resources.displayMetrics.density}",
            memory?.let { "内存" to it },
            "语言" to cfg.locales.get(0).toLanguageTag(),
            "本地服务" to if (container.server.isRunning) "端口 ${LocalEndpoint.port}，局域网访问${if (container.server.lanEnabled) "开" else "关"}" else "没有启动",
        ),
    )
    val config = when (val s = container.sources.state.value) {
        is ConfigState.Ready -> ConfigSummary.build(s.subscriptionUrl, s.url, s.config) { site -> SiteKind.of(site).label }
        else -> null
    }
    val logs = AppLog.snapshot().map { it.format() }
    val crash = CrashReporter.read(context)?.text
    val speed = container.sites.value.entries.mapNotNull { e ->
        e.health?.let { h -> SpeedSummary.Row(e.site.name, h.ok, h.latencyMs, h.checkedAt, h.error) }
    }.takeIf { it.isNotEmpty() }?.let(SpeedSummary::build)
    return DiagnosticInputs(device = device, config = config, logs = logs, crash = crash, speed = speed)
}
