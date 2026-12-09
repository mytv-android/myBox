package com.mytv.box.update

import android.content.Context
import android.content.pm.PackageInstaller
import com.mytv.box.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/** 应用内更新的界面状态（设计稿 S22）：检查 → 发现新版本 → 下载并校验 → 交给系统安装器。 */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object Disabled : UpdateUiState
    data class UpToDate(val versionName: String, val versionCode: Int) : UpdateUiState
    data class Available(val check: UpdateCheck.Available) : UpdateUiState
    data class Downloading(val check: UpdateCheck.Available, val read: Long, val total: Long) : UpdateUiState
    /** [message] 是安装阶段的状态文案（正在安装 / 等待系统确认 / 等授权）。 */
    data class ReadyToInstall(
        val check: UpdateCheck.Available,
        val apk: File,
        val message: String = "",
    ) : UpdateUiState
    data class Failed(val message: String, val retry: UpdateUiState? = null) : UpdateUiState
}

class UpdateController(
    private val context: Context,
    private val repo: UpdateRepository,
    private val settings: SettingsRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<UpdateUiState>(if (repo.enabled) UpdateUiState.Idle else UpdateUiState.Disabled)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()
    private var job: Job? = null

    /** 冷启动时按设置静默检查一次；失败不打扰用户。 */
    fun checkOnLaunch() {
        if (!repo.enabled) return
        scope.launch {
            val s = settings.settings.first()
            if (!s.autoCheckUpdate) return@launch
            runCatching { repo.check(s.updateChannel) }
                .onSuccess { if (it is UpdateCheck.Available) _state.value = UpdateUiState.Available(it) }
        }
    }

    fun check() {
        if (!repo.enabled) { _state.value = UpdateUiState.Disabled; return }
        job?.cancel()
        job = scope.launch {
            _state.value = UpdateUiState.Checking
            _state.value = runCatching { repo.check(settings.settings.first().updateChannel) }.fold(
                onSuccess = {
                    when (it) {
                        is UpdateCheck.Available -> UpdateUiState.Available(it)
                        is UpdateCheck.UpToDate -> UpdateUiState.UpToDate(it.latest.versionName, it.latest.versionCode)
                        UpdateCheck.Disabled -> UpdateUiState.Disabled
                    }
                },
                onFailure = { UpdateUiState.Failed(it.message ?: "检查更新失败") },
            )
        }
    }

    fun download() {
        val check = when (val s = _state.value) {
            is UpdateUiState.Available -> s.check
            is UpdateUiState.Failed -> (s.retry as? UpdateUiState.Available)?.check
            is UpdateUiState.ReadyToInstall -> s.check
            else -> null
        } ?: return
        job?.cancel()
        job = scope.launch {
            _state.value = UpdateUiState.Downloading(check, 0, check.asset.size)
            runCatching {
                repo.download(check.asset, check.manifest.versionCode).collect { p ->
                    _state.value = when (p) {
                        is DownloadProgress.Running -> UpdateUiState.Downloading(check, p.read, p.total)
                        is DownloadProgress.Done -> UpdateUiState.ReadyToInstall(check, p.file)
                    }
                }
            }.onFailure { _state.value = UpdateUiState.Failed(it.message ?: "下载失败", UpdateUiState.Available(check)) }
        }
    }

    /**
     * 交系统 PackageInstaller 安装。没拿到「安装未知应用」权限时先把用户带去授权页；
     * 连授权页都没有的 ROM 就把更新包导出到外部目录，让用户用文件管理器装。
     */
    fun install() {
        val s = when (val state = _state.value) {
            is UpdateUiState.ReadyToInstall -> state
            is UpdateUiState.Failed -> state.retry as? UpdateUiState.ReadyToInstall
            else -> null
        } ?: return
        if (!repo.enabled) return
        job?.cancel()
        job = scope.launch {
            if (!repo.canInstall()) {
                val opened = repo.openInstallPermissionSettings()
                val message = if (opened) {
                    "请先允许 myBox「安装未知应用」，授权后回来再点安装"
                } else {
                    repo.exportForManualInstall(s.apk)?.let { "这个系统没有可用的安装器，更新包已保存到 $it，请用文件管理器安装" }
                        ?: "这个系统没有可用的安装器，请通过应用市场或 U 盘安装更新包"
                }
                _state.value = UpdateUiState.Failed(message, UpdateUiState.ReadyToInstall(s.check, s.apk))
                return@launch
            }
            _state.value = s.copy(
                message = if (repo.silentInstallExpected()) {
                    "正在通过系统安装更新；若系统仍要求确认，请点击继续"
                } else {
                    "正在通过系统安装更新；系统会弹出安装确认，请点击继续"
                },
            )
            runCatching { repo.install(s.apk, s.check.asset) }.fold(
                onSuccess = { result ->
                    if (result == InstallResult.NeedsPermission) {
                        _state.value = UpdateUiState.Failed(
                            "请先允许 myBox「安装未知应用」，授权后回来再点安装",
                            UpdateUiState.ReadyToInstall(s.check, s.apk),
                        )
                    }
                },
                onFailure = {
                    _state.value = UpdateUiState.Failed(it.message ?: "安装失败", UpdateUiState.ReadyToInstall(s.check, s.apk))
                },
            )
        }
    }

    /** PackageInstaller 的结果广播（[InstallStatusReceiver]）回到同一个状态流；进程被杀时状态已丢，只留通知。 */
    fun onInstallStatus(status: Int, message: String) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> updateReadyMessage("系统需要你确认本次安装，请点击继续")
            PackageInstaller.STATUS_SUCCESS -> updateReadyMessage("更新包已安装，应用即将重启")
            else -> {
                val retry = (_state.value as? UpdateUiState.ReadyToInstall)
                    ?.let { UpdateUiState.ReadyToInstall(it.check, it.apk) }
                _state.value = UpdateUiState.Failed(UpdateInstallPolicy.describeStatus(status, message), retry)
            }
        }
    }

    private fun updateReadyMessage(message: String) {
        val s = _state.value as? UpdateUiState.ReadyToInstall ?: return
        _state.value = s.copy(message = message)
    }

    /** 自更新替换进程后回到空闲，并删掉已经装过的安装包。 */
    fun onPackageReplaced() {
        repo.cleanUpDownloads()
        _state.value = if (repo.enabled) UpdateUiState.Idle else UpdateUiState.Disabled
    }
}
