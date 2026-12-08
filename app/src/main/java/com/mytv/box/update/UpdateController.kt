package com.mytv.box.update

import android.content.Context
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
    data class ReadyToInstall(val check: UpdateCheck.Available, val apk: File) : UpdateUiState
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
            if (!settings.settings.first().autoCheckUpdate) return@launch
            runCatching { repo.check(settings.settings.first().updateChannel) }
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

    /** 返回 false 表示还没有「安装未知应用」权限，已经把用户带去授权页。 */
    fun install(): Boolean {
        val s = _state.value as? UpdateUiState.ReadyToInstall ?: return false
        if (!repo.canInstall()) {
            context.startActivity(repo.installPermissionIntent())
            return false
        }
        context.startActivity(repo.installIntent(s.apk))
        return true
    }
}
