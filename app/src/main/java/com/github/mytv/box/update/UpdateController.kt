package com.github.mytv.box.update

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageInstaller
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.ForegroundActivity
import com.github.mytv.box.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/** 应用内更新的界面状态（设计稿 S22）：检查 → 发现新版本 → 下载、校验 → 交给系统安装器。 */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object Disabled : UpdateUiState
    data class UpToDate(val versionName: String, val versionCode: Int) : UpdateUiState
    data class Available(val check: UpdateCheck.Available) : UpdateUiState
    data class Downloading(val check: UpdateCheck.Available, val read: Long, val total: Long) : UpdateUiState
    /** 字节已下完，正在校验 SHA-256、大小和最低系统版本（设计稿 S22「校验」浮条）。 */
    data class Verifying(val check: UpdateCheck.Available) : UpdateUiState
    /** [message] 是安装阶段的状态文案（正在安装 / 等待系统确认 / 等授权）。 */
    data class ReadyToInstall(
        val check: UpdateCheck.Available,
        val apk: File,
        val message: String = "",
    ) : UpdateUiState
    data class Failed(
        val message: String,
        val retry: UpdateUiState? = null,
        /** 检查更新失败时给「在浏览器打开发布页」；安装失败时为 null。 */
        val releaseUrl: String? = null,
        /** 能不能打开「安装未知应用」授权页（打不开就重试系统安装器）。 */
        val canOpenSettings: Boolean = false,
        /** 手动检查花的时间；失败时显示在原因下面。 */
        val durationMs: Long? = null,
    ) : UpdateUiState
}

/** 启动时发现新版本的对话框（设计稿 S22）：每次启动最多弹一次，[metered] 决定要不要显示流量提醒。 */
data class UpdateStartup(val check: UpdateCheck.Available, val metered: Boolean)

/** 镜像线路延迟表（设计稿 S22）：[loading] 时表格显示转圈，[at] 是上次测速时间。 */
data class MirrorTable(
    val loading: Boolean = false,
    val entries: List<MirrorLatency> = emptyList(),
    val at: Long = 0,
    val error: String? = null,
)

class UpdateController(
    private val context: Context,
    private val repo: UpdateRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateUiState>(if (repo.enabled) UpdateUiState.Idle else UpdateUiState.Disabled)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    /** 冷启动发现新版本时的对话框；界面关掉后（暂不更新）本次打开不再弹。 */
    private val _startup = MutableStateFlow<UpdateStartup?>(null)
    val startup: StateFlow<UpdateStartup?> = _startup.asStateFlow()

    /** 设置页的镜像逐线路延迟表。 */
    private val _mirrors = MutableStateFlow(MirrorTable())
    val mirrors: StateFlow<MirrorTable> = _mirrors.asStateFlow()

    /** 失败后会在回前台时自动改用系统安装器：安装结果广播据此决定要不要再发失败通知。 */
    val willFallBackOnForeground: Boolean get() = installFallbackPending

    private var job: Job? = null
    private var downloadId: UUID? = null
    // 启动当帧不算「回到前台」，避免和 checkOnLaunch 重复检查
    private var lastCheckAt = System.currentTimeMillis()
    private var lastForegroundCheckAt = System.currentTimeMillis()

    /** 已经打开过授权页、等用户回来：回前台自动重试（最多 [MAX_PERMISSION_ATTEMPTS] 次）。 */
    private var awaitingPermission = false
    private var permissionAttempts = 0
    /**
     * 已经改用（或只能改用）ROM 自带的系统安装器：不再提交 PackageInstaller 会话，
     * 否则会和系统安装器重复安装，或被系统判为 BLOCKED。
     */
    private var systemInstallerOnly = false
    /** 已进入系统安装器兜底：先记录阶段，再尝试 content:// 与 file://。 */
    private var installStage = STAGE_IDLE
    /** 这次安装已经自动改用过系统安装器：一次安装只兜底一次，避免被取消后无限重开。 */
    private var installFallbackTried = false
    /** 失败回调时应用不在前台（系统安装器盖在前面）：回前台再拉起兜底，后台 startActivity 会被拦。 */
    private var installFallbackPending = false
    /**
     * 会话已经提交、正在等系统确认的安装包。同一个文件再次 install() 会先在 createSession 前
     * abandon 掉这个会话，系统随后回报 STATUS_FAILURE_ABORTED——表现就是「一重试就说安装已取消」。
     */
    private var pendingSessionApk: String? = null

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val workManager get() = WorkManager.getInstance(context.applicationContext)

    init {
        watchForeground()
    }

    /** 冷启动时按设置静默检查一次；发现新版本时弹「发现新版本」对话框，失败不打扰用户。 */
    fun checkOnLaunch() {
        if (!repo.enabled) return
        scope.launch {
            val s = settings.settings.first()
            if (!s.autoCheckUpdate) return@launch
            lastCheckAt = System.currentTimeMillis()
            runCatching { repo.check(s.updateChannel) }.onSuccess {
                if (it is UpdateCheck.Available) {
                    _state.value = UpdateUiState.Available(it)
                    _startup.value = UpdateStartup(it, metered())
                }
            }
        }
    }

    /** 暂不更新：只在这次打开期间不再提醒（连同浮动更新条一起收起），下次启动还会提示。 */
    fun dismissStartup() {
        _startup.value = null
        if (_state.value is UpdateUiState.Available) _state.value = UpdateUiState.Idle
    }

    fun check() {
        if (!repo.enabled) { _state.value = UpdateUiState.Disabled; return }
        job?.cancel()
        job = scope.launch {
            _state.value = UpdateUiState.Checking
            val started = System.currentTimeMillis()
            lastCheckAt = started
            val result = runCatching { repo.check(settings.settings.first().updateChannel) }
            val elapsed = System.currentTimeMillis() - started
            _state.value = result.fold(
                onSuccess = {
                    when (it) {
                        is UpdateCheck.Available -> UpdateUiState.Available(it)
                        is UpdateCheck.UpToDate -> UpdateUiState.UpToDate(it.latest.versionName, it.latest.versionCode)
                        UpdateCheck.Disabled -> UpdateUiState.Disabled
                    }
                },
                onFailure = {
                    UpdateUiState.Failed(
                        it.message ?: "检查更新失败",
                        releaseUrl = RELEASES_PAGE,
                        durationMs = elapsed,
                    )
                },
            )
        }
    }

    /**
     * 下载安装包：用 WorkManager 前台任务（设计稿 S22），应用退到后台也不中断；
     * 这里只观察进度并把「半截文件」的取消交给 [cancelDownload]。
     */
    fun download() {
        val check = currentCheck() ?: return
        job?.cancel()
        // 新一轮下载重新计授权尝试次数
        permissionAttempts = 0
        awaitingPermission = false
        systemInstallerOnly = false
        installStage = STAGE_IDLE
        installFallbackTried = false
        installFallbackPending = false
        pendingSessionApk = null
        downloadId?.let { workManager.cancelWorkById(it) }
        val request = OneTimeWorkRequestBuilder<UpdateDownloadWorker>()
            .setInputData(
                workDataOf(
                    UpdateDownloadWorker.KEY_ASSET to json.encodeToString(ApkAsset.serializer(), check.asset),
                    UpdateDownloadWorker.KEY_VERSION to check.manifest.versionCode,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        downloadId = request.id
        workManager.enqueueUniqueWork(UpdateDownloadWorker.WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        _state.value = UpdateUiState.Downloading(check, 0, check.asset.size)
        job = scope.launch {
            while (isActive) {
                val info = withContext(Dispatchers.IO) {
                    runCatching { workManager.getWorkInfoById(request.id).get() }.getOrNull()
                }
                if (info == null) { delay(POLL_MS); continue }
                val progress = info.progress
                when (info.state) {
                    androidx.work.WorkInfo.State.RUNNING -> {
                        if (progress.getBoolean(UpdateDownloadWorker.KEY_VERIFYING, false)) {
                            _state.value = UpdateUiState.Verifying(check)
                        } else {
                            val read = progress.getLong(UpdateDownloadWorker.KEY_READ, 0)
                            val total = progress.getLong(UpdateDownloadWorker.KEY_TOTAL, check.asset.size)
                            _state.value = UpdateUiState.Downloading(check, read, total)
                        }
                    }
                    androidx.work.WorkInfo.State.SUCCEEDED -> {
                        val path = info.outputData.getString(UpdateDownloadWorker.KEY_PATH)
                        if (path != null) _state.value = UpdateUiState.ReadyToInstall(check, File(path))
                        else _state.value = UpdateUiState.Failed("下载完成但没有拿到安装包", UpdateUiState.Available(check))
                        return@launch
                    }
                    androidx.work.WorkInfo.State.FAILED -> {
                        val message = info.outputData.getString(UpdateDownloadWorker.KEY_ERROR) ?: "下载失败"
                        _state.value = UpdateUiState.Failed(message, UpdateUiState.Available(check))
                        return@launch
                    }
                    androidx.work.WorkInfo.State.CANCELLED -> {
                        _state.value = UpdateUiState.Available(check)
                        return@launch
                    }
                    else -> Unit
                }
                delay(POLL_MS)
            }
        }
    }

    /** 取消下载并删掉半截文件（设计稿 S22 下载浮条的 ✕）。 */
    fun cancelDownload() {
        val check = when (val s = _state.value) {
            is UpdateUiState.Downloading -> s.check
            is UpdateUiState.Verifying -> s.check
            else -> currentCheck()
        } ?: return
        val id = downloadId
        job?.cancel()
        downloadId = null
        scope.launch {
            // 取消是异步的：等 WorkManager 真的停下再删，避免任务最后又写回半截文件
            if (id != null) withContext(Dispatchers.IO) {
                runCatching { workManager.cancelWorkById(id).result.get(5, java.util.concurrent.TimeUnit.SECONDS) }
            }
            repo.deletePartial(check.manifest.versionCode)
            _state.value = UpdateUiState.Available(check)
        }
    }

    /**
     * 交系统安装。设计稿 S22：不提前判断「安装未知应用」权限，先真的去装；
     * 系统要求授权时才打开授权页，回到前台自动重试（最多两次），之后交给系统安装器。
     */
    fun install() {
        val s = when (val state = _state.value) {
            is UpdateUiState.ReadyToInstall -> state
            is UpdateUiState.Failed -> state.retry as? UpdateUiState.ReadyToInstall
            else -> null
        } ?: return
        if (!repo.enabled) return
        val apkPath = s.apk.absolutePath
        if (pendingSessionApk == apkPath) {
            // 上一个会话还在等系统确认：再提交会让 createSession 前的清理把它 abandon 掉
            _state.value = s.copy(message = "安装会话已提交，请在系统弹出的安装确认里继续")
            return
        }
        installFallbackTried = false
        installFallbackPending = false
        installStage = STAGE_IDLE
        job?.cancel()
        job = scope.launch {
            awaitingPermission = false
            if (systemInstallerOnly) {
                // 会话已经被系统拦下或失败过：再提交只会重复失败，直接交给 ROM 安装器
                if (!repo.canInstall()) { requestPermission(s); return@launch }
                if (!handOffToSystemInstaller(s)) requestPermission(s)
                return@launch
            }
            if (UpdateInstallPolicy.preferSystemInstallerBeforeSession(Build.VERSION.SDK_INT) &&
                ForegroundActivity.get() != null && handOffToSystemInstaller(s)
            ) {
                return@launch
            }
            _state.value = s.copy(
                message = if (repo.silentInstallExpected()) {
                    "正在通过系统安装更新；若系统仍要求确认，请点击继续"
                } else {
                    "正在通过系统安装更新；系统会弹出安装确认，请点击继续"
                },
            )
            val result = runCatching { repo.install(s.apk, s.check.asset) }
            result.onFailure {
                _state.value = UpdateUiState.Failed(it.message ?: "安装失败", UpdateUiState.ReadyToInstall(s.check, s.apk))
            }.onSuccess { r ->
                when (r) {
                    InstallResult.Launched -> pendingSessionApk = apkPath
                    InstallResult.NeedsPermission -> requestPermission(s)
                    InstallResult.NoInstaller -> showSystemInstallerFailure(s)
                }
            }
        }
    }

    /**
     * 打开「安装未知应用」授权页；最多两次。页面打不开或次数用尽时先把校验过的安装包交给 ROM
     * 自己的安装器（不受本应用 appop 限制），连安装器都拉不起来就保留安装包并提示重试。
     */
    private suspend fun requestPermission(s: UpdateUiState.ReadyToInstall) {
        permissionAttempts++
        val exhausted = permissionAttempts > MAX_PERMISSION_ATTEMPTS
        if (!exhausted && repo.openInstallPermissionSettings()) {
            awaitingPermission = true
            _state.value = UpdateUiState.Failed(
                "在系统设置里打开 myBox 的「安装未知应用」，回到 myBox 后会自动继续安装",
                UpdateUiState.ReadyToInstall(s.check, s.apk), canOpenSettings = true,
            )
            return
        }
        if (handOffToSystemInstaller(s)) return
        showSystemInstallerFailure(s)
    }

    /**
     * 兜底：让 ROM 自己的安装器安装。成功后停在「等待系统安装」，清掉授权卡片和错误文案；
     * 这里不再提交 PackageInstaller 会话，否则会和系统安装器重复安装。
     */
    private suspend fun handOffToSystemInstaller(s: UpdateUiState.ReadyToInstall): Boolean {
        installStage = STAGE_WAITING_INSTALLER
        cancelInstallNotification()
        val launched = runCatching { repo.launchSystemInstaller(s.apk, s.check.asset) }.getOrDefault(false)
        if (!launched) {
            installStage = STAGE_IDLE
            return false
        }
        awaitingPermission = false
        systemInstallerOnly = true
        _state.value = UpdateUiState.ReadyToInstall(
            s.check, s.apk, "已经交给系统安装器，请在系统弹出的安装确认里继续",
        )
        return true
    }

    private fun showSystemInstallerFailure(s: UpdateUiState.ReadyToInstall) {
        val message = "系统安装器无法启动，请稍后重试更新"
        _state.value = UpdateUiState.Failed(message, UpdateUiState.ReadyToInstall(s.check, s.apk))
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun cancelInstallNotification() {
        context.getSystemService(NotificationManager::class.java)?.cancel(InstallStatusReceiver.NOTIFICATION_ID)
    }

    /** 镜像逐线路测速（设计稿 S22）：手动选的线路排第一，其余按延迟排序。 */
    fun refreshMirrors() {
        if (_mirrors.value.loading) return
        scope.launch {
            _mirrors.value = _mirrors.value.copy(loading = true, error = null)
            val channel = settings.settings.first().updateChannel
            runCatching { withContext(Dispatchers.IO) { repo.mirrorTable(channel) } }.fold(
                onSuccess = { list -> _mirrors.value = MirrorTable(loading = false, entries = list, at = System.currentTimeMillis()) },
                onFailure = { _mirrors.value = _mirrors.value.copy(loading = false, error = it.message ?: "测速失败") },
            )
        }
    }

    /** PackageInstaller 的结果广播（[InstallStatusReceiver]）回到同一个状态流；进程被杀时状态已丢，只留通知。 */
    fun onInstallStatus(status: Int, message: String) {
        pendingSessionApk = null
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> updateReadyMessage("系统需要你确认本次安装，请点击继续")
            PackageInstaller.STATUS_SUCCESS -> {
                installFallbackPending = false
                updateReadyMessage("更新包已安装，应用即将重启")
            }
            else -> onInstallFailure(status, message)
        }
    }

    /**
     * 系统返回了确认 Intent，但这台 ROM 没有任何 Activity 能处理它（例如 CONFIRM_INSTALL）。
     * 这不是会话失败状态，原兜底不会触发；把已校验 APK 改交 ROM 自带安装器。
     *
     * @return true 表示已经接手（已拉起、排队到前台，或已展示失败提示）。
     */
    fun onInstallConfirmationUnavailable(): Boolean {
        val ready = readyToInstall() ?: return false
        if (installFallbackTried) return false
        if (ForegroundActivity.get() == null) {
            installStage = STAGE_WAITING_INSTALLER
            installFallbackPending = true
            _state.value = UpdateUiState.ReadyToInstall(
                ready.check,
                ready.apk,
                "系统安装确认界面无法打开，回到 myBox 后会自动改用系统安装器",
            )
            return true
        }
        installFallbackTried = true
        scope.launch { fallBackToSystemInstaller(ready) }
        return true
    }

    /**
     * 会话失败：取消 / 被拦 / 笼统失败时，只要包校验过、文件还在、系统允许安装，
     * 就自动改用 ROM 自带的安装器；包本身有问题（无效、冲突、空间、不兼容）只报原始原因。
     */
    private fun onInstallFailure(status: Int, message: String) {
        val ready = readyToInstall()
        if (!UpdateInstallPolicy.canFallBackToSystemInstaller(status)) {
            _state.value = UpdateUiState.Failed(UpdateInstallPolicy.describeStatus(status, message), ready)
            return
        }
        if (status == PackageInstaller.STATUS_FAILURE_BLOCKED && !repo.canInstall()) {
            // 没有「安装未知应用」权限：不兜底，仍然给授权卡片
            systemInstallerOnly = true
            _state.value = UpdateUiState.Failed(
                UpdateInstallPolicy.describeStatus(status, message), ready, canOpenSettings = true,
            )
            return
        }
        if (ready == null || !ready.apk.isFile || !repo.canInstall()) {
            _state.value = UpdateUiState.Failed(UpdateInstallPolicy.describeStatus(status, message), ready)
            return
        }
        if (installFallbackTried) {
            // 这次安装已经兜过一次：系统安装器也被取消，停在提示上等用户手动再点
            _state.value = UpdateUiState.Failed(
                "${UpdateInstallPolicy.describeStatus(status, message)}；已经改用系统安装器，安装仍未完成",
                ready,
            )
            return
        }
        if (status == PackageInstaller.STATUS_FAILURE_BLOCKED) systemInstallerOnly = true
        if (ForegroundActivity.get() == null) {
            // 系统安装器界面盖在前面：后台 startActivity 会被拦，回前台再拉
            installStage = STAGE_WAITING_INSTALLER
            installFallbackPending = true
            _state.value = UpdateUiState.ReadyToInstall(
                ready.check, ready.apk, "系统安装会话未完成，回到 myBox 后会自动改用系统安装器",
            )
            return
        }
        installFallbackTried = true
        scope.launch { fallBackToSystemInstaller(ready) }
    }

    /** 把校验过的包交给 ROM 安装器；content:// 与 file:// 都拉不起时保留 APK，提示稍后重试。 */
    private suspend fun fallBackToSystemInstaller(s: UpdateUiState.ReadyToInstall) {
        installFallbackPending = false
        if (handOffToSystemInstaller(s)) return
        showSystemInstallerFailure(s)
    }

    private fun readyToInstall(): UpdateUiState.ReadyToInstall? =
        (_state.value as? UpdateUiState.ReadyToInstall)
            ?: ((_state.value as? UpdateUiState.Failed)?.retry as? UpdateUiState.ReadyToInstall)

    /** 自更新替换进程后回到空闲，并删掉已经装过的安装包。 */
    fun onPackageReplaced() {
        installFallbackPending = false
        installStage = STAGE_IDLE
        pendingSessionApk = null
        repo.cleanUpDownloads()
        _state.value = if (repo.enabled) UpdateUiState.Idle else UpdateUiState.Disabled
    }

    /** Worker 里真正下载：前台通知由 Worker 负责，这里只把仓库的进度流交出去。 */
    fun downloadForWorker(asset: ApkAsset, versionCode: Int): Flow<DownloadProgress> = repo.download(asset, versionCode)

    /** 浮动条上的「重试」：按当前状态决定是重新下载、再次安装还是重新检查。 */
    fun retryBanner() {
        when (val s = _state.value) {
            is UpdateUiState.Failed -> when (s.retry) {
                is UpdateUiState.Available -> download()
                is UpdateUiState.ReadyToInstall -> install()
                else -> check()
            }
            else -> Unit
        }
    }

    /**
     * 关掉浮动条（设计稿 S22 失败状态的 ✕、「稍后」）：
     * 授权卡片收起后回到「安装包已就绪」，下次点安装还能继续；发现新版本收起点右上角更新即可。
     */
    fun dismissBanner() {
        when (val s = _state.value) {
            is UpdateUiState.Failed -> _state.value = (s.retry as? UpdateUiState.ReadyToInstall) ?: UpdateUiState.Idle
            is UpdateUiState.Available -> _state.value = UpdateUiState.Idle
            else -> Unit
        }
    }

    private fun currentCheck(): UpdateCheck.Available? = when (val s = _state.value) {
        is UpdateUiState.Available -> s.check
        is UpdateUiState.Failed -> (s.retry as? UpdateUiState.Available)?.check
        is UpdateUiState.ReadyToInstall -> s.check
        else -> null
    }

    private fun updateReadyMessage(message: String) {
        val s = _state.value as? UpdateUiState.ReadyToInstall ?: return
        _state.value = s.copy(message = message)
    }

    /**
     * 回到前台（设计稿 S22）：
     * - 等授权后自动重试安装，最多两次；
     * - 距上次检查超过 30 分钟、且不在下载中，就再检查一次（失败不打扰）。
     */
    private fun watchForeground() {
        val app = context.applicationContext as? Application ?: return
        val started = AtomicInteger(0)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started.getAndIncrement() == 0) onForeground()
            }

            override fun onActivityStopped(activity: Activity) {
                started.updateAndGet { (it - 1).coerceAtLeast(0) }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun onForeground() {
        // 回到前台说明系统确认界面已经离开：允许用户再次提交安装
        pendingSessionApk = null
        if (installFallbackPending) {
            installFallbackPending = false
            val retry = readyToInstall()
            if (retry != null && !installFallbackTried && installStage == STAGE_WAITING_INSTALLER) {
                installFallbackTried = true
                scope.launch { fallBackToSystemInstaller(retry) }
                return
            }
        }
        val now = System.currentTimeMillis()
        if (awaitingPermission) {
            awaitingPermission = false
            val retry = ((_state.value as? UpdateUiState.Failed)?.retry as? UpdateUiState.ReadyToInstall)
            if (retry != null) {
                install()
                return
            }
        }
        val st = _state.value
        if (now - lastCheckAt < FOREGROUND_CHECK_MS) return
        if (st is UpdateUiState.Downloading || st is UpdateUiState.Verifying || st is UpdateUiState.ReadyToInstall || st is UpdateUiState.Checking) return
        if (now - lastForegroundCheckAt < FOREGROUND_CHECK_MS) return
        lastForegroundCheckAt = now
        lastCheckAt = now
        scope.launch {
            val s = settings.settings.first()
            if (!s.autoCheckUpdate) return@launch
            val result = runCatching { repo.check(s.updateChannel) }.getOrNull() ?: return@launch
            if (result is UpdateCheck.Available && _state.value !is UpdateUiState.Downloading) {
                _state.value = UpdateUiState.Available(result)
            }
        }
    }

    /** 按流量计费的网络：启动对话框显示「下载要用约 N MB 流量」。 */
    private fun metered(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }.getOrDefault(false)

    companion object {
        /** 回前台隔 30 分钟再检查（设计稿 S22）。 */
        private const val FOREGROUND_CHECK_MS = 30 * 60_000L
        private const val POLL_MS = 500L
        private const val MAX_PERMISSION_ATTEMPTS = 2
        private const val STAGE_IDLE = "idle"
        private const val STAGE_WAITING_INSTALLER = "waiting_installer"
        val RELEASES_PAGE = "https://github.com/" + BuildConfig.UPDATE_REPO + "/releases"
    }
}
