package com.github.mytv.box.sync

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.PlayerSettingsRepository
import com.github.mytv.box.data.SettingsRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.data.db.AppDatabase
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.library.MediaLibrary
import com.github.mytv.box.library.crypto.SecretCipher
import com.github.mytv.box.ui.theme.isTelevision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// ---------------------------------------------------------------------------------------------
// 同步（设计稿 S23）：账号、触发、三方合并、冲突、设备列表、电视扫码设置。做法沿用 myMusic 的 SyncCoordinator：
// - 触发：本机改动后等 30 秒（WorkManager 唯一任务，REPLACE 合并连续改动；网络约束按「只用 Wi-Fi」选
//   UNMETERED 或 CONNECTED）；应用回到前台、点「立即同步」时马上做一次。离线时一切照常，只是不上传。
// - 改动检测：观察各仓库的 Flow / Room 表（防抖），不改各功能的写入代码；改动时间记在「影子」里。
// - 有未处理的冲突时照常下载、应用其余的改动，但不上传；处理一处冲突后立即同步一次。
// ---------------------------------------------------------------------------------------------

enum class SyncStatus { Off, Idle, Syncing, Ok, Attention, Error, NeedsCredentials }

/** 各类数据的条数（第一次合并的对比表、「同步哪些」的说明）。 */
data class SyncCounts(
    val favorites: Int = 0,
    val history: Int = 0,
    val configs: Int = 0,
    val lives: Int = 0,
    val drives: Int = 0,
    val emby: Int = 0,
    val roots: Int = 0,
    val choices: Int = 0,
    val rules: Int = 0,
) {
    /** 除设置外有没有数据（设置每台设备都有，不算）。 */
    val isEmpty: Boolean get() = favorites + history + configs + lives + drives + emby + roots + choices + rules == 0

    companion object {
        fun of(sections: SyncSections): SyncCounts {
            fun n(s: SyncSection) = sections[s.key].orEmpty().values.count { !it.deleted }
            return SyncCounts(
                n(SyncSection.Favorites), n(SyncSection.History), n(SyncSection.Configs), n(SyncSection.Lives),
                n(SyncSection.Drives), n(SyncSection.Emby), n(SyncSection.Roots), n(SyncSection.ScrapeChoices), n(SyncSection.ScrapeRules),
            )
        }
    }
}

/** 第一次连上已有数据的账号：先读云端，列出两边各有多少，再让人选。 */
data class InitialPrompt(
    /** 「客厅电视」。 */
    val remoteDevice: String,
    val remoteAt: Long,
    val local: SyncCounts,
    val remote: SyncCounts,
)

/** 冲突卡片。 */
data class SyncConflictUi(
    val id: String,
    val section: SyncSection,
    val title: String,
    /** 「这台手机，20:14」 + 「删除了这个配置」。 */
    val localWho: String,
    val localWhat: String,
    val localDeleted: Boolean,
    val remoteWho: String,
    val remoteWhat: String,
    val remoteDeleted: Boolean,
    val keepLocalLabel: String,
    val keepRemoteLabel: String,
)

data class SyncUiState(
    val prefs: SyncPrefs = SyncPrefs(),
    val status: SyncStatus = SyncStatus.Off,
    /** 状态卡片的第二行：「21:52 同步过，没有需要处理的事」、出错原因、进度。 */
    val message: String = "",
    val lastSyncAt: Long = 0,
    val devices: List<SyncDevice> = emptyList(),
    val deviceId: String = "",
    /** 这台设备在别的设备上显示的名字（用户起的，或型号）。 */
    val deviceName: String = "",
    /** 用户自己起的名字；空 = 用型号。 */
    val customDeviceName: String = "",
    /** 没起名字时用的（型号）。 */
    val defaultDeviceName: String = "",
    /** 「这台手机」「这台电视」「这台平板」。 */
    val selfLabel: String = "这台设备",
    val initial: InitialPrompt? = null,
    val conflicts: Int = 0,
    val hasCredentials: Boolean = false,
) {
    val account: SyncAccount? get() = prefs.account
    val busy: Boolean get() = status == SyncStatus.Syncing
}

/** 电视扫码提交后的进度：电视上显示、手机页面轮询。 */
enum class SetupPhase { Working, NeedsChoice, Done, Failed }

data class SyncSetupUi(val phase: SetupPhase, val text: String)

/** 提交以后走到了哪一步；连上以后的细节（合并、同步、出错）从 [SyncUiState] 推出来。 */
private sealed interface SetupProgress {
    data object Testing : SetupProgress
    data object Connected : SetupProgress
    data class Failed(val message: String) : SetupProgress
}

/** Worker 用：这一轮怎么结束的。 */
enum class SyncRun { Done, Skipped, Retry, Failed }

@OptIn(FlowPreview::class)
class SyncRepository(
    context: Context,
    private val scope: CoroutineScope,
    okHttp: OkHttpClient,
    private val settings: SettingsRepository,
    private val playerSettings: PlayerSettingsRepository,
    private val sources: SourceRepository,
    private val userLives: UserLiveSources,
    private val appDb: AppDatabase,
    history: HistoryRepository,
    private val media: MediaLibrary,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val appContext = context.applicationContext
    private val files = SyncFiles(appContext.filesDir)
    private val secrets = SyncSecretStore(files.credentialsFile, SecretCipher.androidKeystore(KEY_ALIAS))
    private val db: SyncDatabase = SyncDatabase.create(appContext)
    private val local = SyncLocalData(settings, playerSettings, sources, userLives, appDb, history, media, files, now)

    /** 同步用的 HTTP：不走磁盘缓存（同步文件不能读到旧的），局域网 NAS 不走代理，其余跟应用的网络设置一致。 */
    private val http: OkHttpClient = okHttp.newBuilder()
        .cache(null)
        .proxySelector(com.github.mytv.box.library.net.LanProxySelector(fallback = { okHttp.proxySelector }))
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(40, TimeUnit.SECONDS)
        .build()

    /** 一次只跑一轮同步。 */
    private val syncLock = Mutex()

    /** 读写本机数据、影子、快照时持有：观察到的改动和同步的应用不会交错。 */
    private val localLock = Mutex()

    private val _state = MutableStateFlow(SyncUiState())
    val state: StateFlow<SyncUiState> = _state.asStateFlow()

    /** 设置页那一行的一句话（「同步到坚果云」「有 1 处需要你决定」）；没设置同步时为 null。 */
    val summary: StateFlow<String?> = _state.map(::summaryOf).stateIn(scope, SharingStarted.Eagerly, null)

    val conflicts: Flow<List<SyncConflictUi>> = combine(db.conflicts().observe(), _state) { list, s -> list.mapNotNull { toUi(it, s) } }

    /** 电视扫码设置的一次性页面（AppContainer 注册到本地服务）。 */
    val setupRoute = SyncSetupRoute()

    private val setupProgress = MutableStateFlow<SetupProgress?>(null)

    /** 第一次合并等用户选择时，把读到的云端留着，选完直接用。 */
    @Volatile private var pendingInitial: InitialPrompt? = null

    private var observeJob: Job? = null
    private val dirty = ConcurrentHashMap.newKeySet<SyncSection>()

    init {
        scope.launch(Dispatchers.IO) {
            val st = ensureDevice()
            publish(st, files.prefs())
            if (files.prefs().account != null) {
                startObserving()
                requestSync(delayMs = 0, onlyIfStale = true)
            }
        }
        db.conflicts().observe().onEach { list -> _state.update { it.copy(conflicts = list.size) } }.launchIn(scope)
        watchForeground()
    }

    // ------------------------------------------------------------------------------------ 公开操作

    /** 立即同步（「立即同步」按钮、设置页）。不受「只用 Wi-Fi」限制：是用户自己点的。 */
    fun syncNow() {
        scope.launch { runSync(manual = true) }
    }

    /** 测试连接：能登录、能读写同步位置。成功返回账号名。 */
    suspend fun test(account: SyncAccount, credentials: SyncCredentials): Result<String> = withContext(Dispatchers.IO) {
        try {
            Result.success(createSyncBackend(account, credentials, http).test())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 连接（或更换）账号：先测试，成功了保存账号和加密的凭据，马上同步一次。云端已经有数据时，
     * [state] 的 initial 不为空，界面弹出合并方式的选择。
     */
    suspend fun connect(account: SyncAccount, credentials: SyncCredentials): Result<Unit> {
        val result = syncLock.withLock {
            withContext(Dispatchers.IO) {
                val before = _state.value
                setStatus(SyncStatus.Syncing, "正在测试连接")
                try {
                    val login = createSyncBackend(account, credentials, http).test()
                    val saved = account.copy(login = login)
                    val prefs = files.prefs()
                    if (prefs.account?.identity != saved.identity) {
                        db.conflicts().clear()
                        pendingInitial = null
                    }
                    files.savePrefs(prefs.copy(account = saved))
                    secrets.save(credentials)
                    files.saveState(files.state().copy(lastError = ""))
                    publish()
                    startObserving()
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // 新账号没连上：原来的账号（如果有）照旧，状态卡片不跟着报错，错误显示在填写页上
                    setStatus(before.status, before.message)
                    Result.failure(e)
                }
            }
        }
        if (result.isFailure) return result
        runSync(manual = true)
        return Result.success(Unit)
    }

    /** 第一次合并：选了一种方式。 */
    fun chooseInitial(strategy: InitialStrategy) {
        scope.launch { runSync(manual = true, initialChoice = strategy) }
    }

    /** 第一次合并：取消。账号保留，不同步，下次打开同步页再问。 */
    fun cancelInitial() {
        pendingInitial = null
        _state.update { it.copy(initial = null, status = SyncStatus.Idle, message = "还没有和云端合并") }
        if (setupProgress.value == SetupProgress.Connected) {
            setupProgress.value = SetupProgress.Failed("电视上取消了合并。账号已经保存，到同步页点「立即同步」再选")
        }
    }

    /** 断开：删掉账号、凭据、快照和冲突；本机数据不动。 */
    fun disconnect() {
        scope.launch(Dispatchers.IO) {
            syncLock.withLock {
                localLock.withLock {
                    observeJob?.cancel()
                    observeJob = null
                    runCatching { WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME) }
                    secrets.clear()
                    files.savePrefs(files.prefs().copy(account = null))
                    files.saveBase(null)
                    files.saveShadow(emptyMap())
                    files.saveState(files.state().copy(baseIdentity = "", lastSyncAt = 0, lastError = "", devices = emptyList()))
                    db.conflicts().clear()
                    pendingInitial = null
                }
                _state.update { it.copy(initial = null, status = SyncStatus.Off, message = "") }
                publish()
            }
        }
    }

    fun setCategory(category: SyncCategory, enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            files.savePrefs(files.prefs().let { p -> p.copy(disabled = if (enabled) p.disabled - category else p.disabled + category) })
            publish()
            if (enabled) {
                runSync(manual = true)
            } else {
                // 关掉的分类不再记改动；再打开时重新看一遍（和快照一样的沿用快照的时间），关着期间云端的改动不会被旧的影子盖回去
                localLock.withLock { files.saveShadow(files.shadow() - SyncSection.of(setOf(category)).map { it.key }.toSet()) }
            }
        }
    }

    fun setAutoSync(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            files.savePrefs(files.prefs().copy(autoSync = enabled))
            publish()
            if (enabled) requestSync(delayMs = 0) else runCatching { WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME) }
        }
    }

    /** 改了网络条件：重新排一次，让等着的同步换上新的约束。 */
    fun setWifiOnly(enabled: Boolean) {
        scope.launch(Dispatchers.IO) {
            files.savePrefs(files.prefs().copy(wifiOnly = enabled))
            publish()
            requestSync(delayMs = CHANGE_DELAY_MS)
        }
    }

    fun setDeviceName(name: String) {
        scope.launch(Dispatchers.IO) {
            files.saveState(files.state().copy(deviceName = name.trim().take(40)))
            publish()
            requestSync(delayMs = CHANGE_DELAY_MS)
        }
    }

    /** 处理一处冲突：两个按钮，不做「以后都这样」。处理完立即同步一次。 */
    fun resolveConflict(id: String, keepLocal: Boolean) {
        scope.launch(Dispatchers.IO) {
            syncLock.withLock {
                localLock.withLock {
                    val entity = db.conflicts().get(id) ?: return@withLock
                    val section = SyncSection.of(entity.section) ?: return@withLock
                    val localRec = entity.local?.let(::decodeRecord)
                    val remoteRec = entity.remote?.let(::decodeRecord)
                    val deviceId = files.state().deviceId
                    val t = now()
                    // 快照对齐到云端：留本机的 → 本机算新改动，下一轮上传；用云端的 → 三边一样，什么都不用做
                    val base = files.base().orEmpty().toMutableMap()
                    val bs = base[section.key].orEmpty().toMutableMap()
                    if (remoteRec != null) bs[entity.key] = remoteRec else bs.remove(entity.key)
                    base[section.key] = bs
                    val shadow = files.shadow().toMutableMap()
                    val ss = shadow[section.key].orEmpty().toMutableMap()
                    if (keepLocal) {
                        ss[entity.key] = if (localRec.present) localRec!!.copy(updatedAt = t, by = deviceId)
                        else SyncRecord(updatedAt = localRec?.updatedAt ?: 0, deletedAt = t, by = deviceId)
                    } else {
                        local.applyOne(section, entity.key, remoteRec?.takeIf { it.present })
                        ss[entity.key] = remoteRec ?: SyncRecord(deletedAt = t, by = deviceId)
                    }
                    shadow[section.key] = ss
                    files.saveBase(base)
                    files.saveShadow(shadow)
                    db.conflicts().delete(id)
                }
            }
            runSync(manual = true)
        }
    }

    /** 本机各类数据的条数（「同步哪些」每一行的说明）。 */
    suspend fun localCounts(): SyncCounts = withContext(Dispatchers.IO) {
        SyncCounts.of(SyncSection.entries.filter { it != SyncSection.Settings }.associate { s -> s.key to local.read(s).mapValues { SyncRecord(data = it.value.data) } })
    }

    // ------------------------------------------------------------------------------------ 电视扫码

    /** 开一个一次性设置页。手机提交后电视测试连接、同步；进度给手机页面轮询。 */
    fun startSetup(theme: SyncSetupTheme): SyncSetupSession {
        setupProgress.value = null
        return setupRoute.start(
            theme,
            onSubmit = { submission ->
                setupProgress.value = SetupProgress.Testing
                scope.launch {
                    val r = connect(submission.account, submission.credentials)
                    setupProgress.value = if (r.isSuccess) SetupProgress.Connected
                    else SetupProgress.Failed(r.exceptionOrNull()?.let(::describe) ?: "连接失败")
                }
            },
            status = ::setupStatus,
        )
    }

    fun stopSetup(session: SyncSetupSession?) = setupRoute.stop(session)

    /** 电视上看的提交进度（null = 还没提交）。 */
    val setup: StateFlow<SyncSetupUi?> = combine(setupProgress, _state, ::setupUi).stateIn(scope, SharingStarted.Eagerly, null)

    private fun setupUi(p: SetupProgress?, s: SyncUiState): SyncSetupUi? = when (p) {
        null -> null
        SetupProgress.Testing -> SyncSetupUi(SetupPhase.Working, s.message.takeIf { s.status == SyncStatus.Syncing && it.isNotBlank() } ?: "正在测试连接…")
        is SetupProgress.Failed -> SyncSetupUi(SetupPhase.Failed, p.message)
        SetupProgress.Connected -> when {
            s.initial != null -> SyncSetupUi(SetupPhase.NeedsChoice, "云端已经有数据了，选一下怎么合并")
            s.status == SyncStatus.Syncing -> SyncSetupUi(SetupPhase.Working, s.message.ifBlank { "正在同步…" })
            s.status == SyncStatus.Error || s.status == SyncStatus.NeedsCredentials -> SyncSetupUi(SetupPhase.Failed, s.message.ifBlank { "同步没有完成" })
            else -> SyncSetupUi(SetupPhase.Done, "已连上 " + (s.account?.title ?: "同步"))
        }
    }

    private fun setupStatus(): SyncSetupStatus {
        val ui = setupUi(setupProgress.value, _state.value) ?: return SyncSetupStatus("working", "已交给电视", "电视正在测试连接…")
        return when (ui.phase) {
            SetupPhase.Working -> SyncSetupStatus("working", "电视正在处理", ui.text)
            SetupPhase.NeedsChoice -> SyncSetupStatus("needs_tv", "请在电视上继续", "云端已经有数据了。请在电视上选择怎么和电视上的数据合在一起。")
            SetupPhase.Done -> SyncSetupStatus("success", "连接成功", "电视已经${ui.text.removePrefix("已")}，可以关掉这个页面了。")
            SetupPhase.Failed -> SyncSetupStatus("error", "没有完成", ui.text.trimEnd('。') + "。要重试的话，请在电视上换一个二维码。")
        }
    }

    // ------------------------------------------------------------------------------------ 同步主流程

    /**
     * 跑一轮同步。[manual] = 用户点的（不看自动同步开关）；[initialChoice] = 第一次合并时用户选的方式。
     */
    suspend fun runSync(manual: Boolean, initialChoice: InitialStrategy? = null): SyncRun = syncLock.withLock {
        withContext(Dispatchers.IO) {
            val prefs = files.prefs()
            val account = prefs.account ?: return@withContext SyncRun.Skipped
            if (!manual && !prefs.autoSync) return@withContext SyncRun.Skipped
            if (pendingInitial != null && initialChoice == null) {
                if (manual) _state.update { it.copy(initial = pendingInitial) }
                return@withContext SyncRun.Skipped
            }
            val credentials = secrets.load()
            if (credentials == null || credentials.isEmpty) {
                setStatus(SyncStatus.NeedsCredentials, credentialsMessage(account))
                return@withContext SyncRun.Failed
            }
            try {
                syncOnce(account, credentials, prefs.sections, initialChoice)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SyncException) {
                AppLog.w(TAG, "同步失败：${e.kind} ${e.message}")
                when (e.kind) {
                    SyncFailure.Auth -> {
                        fail(SyncStatus.NeedsCredentials, describe(e))
                        SyncRun.Failed
                    }
                    SyncFailure.Network -> {
                        fail(SyncStatus.Error, "离线，等联网后自动同步")
                        SyncRun.Retry
                    }
                    else -> {
                        fail(SyncStatus.Error, describe(e))
                        if (e.kind == SyncFailure.Unknown || e.kind == SyncFailure.Precondition) SyncRun.Retry else SyncRun.Failed
                    }
                }
            } catch (e: Exception) {
                AppLog.w(TAG, "同步失败：${e.javaClass.simpleName} ${e.message}")
                fail(SyncStatus.Error, describe(e))
                SyncRun.Retry
            }
        }
    }

    private suspend fun syncOnce(account: SyncAccount, credentials: SyncCredentials, enabled: Set<SyncSection>, initialChoice: InitialStrategy?): SyncRun {
        val backend = createSyncBackend(account, credentials, http)
        var acct = account
        setStatus(SyncStatus.Syncing, "正在读取云端")
        return readMergeWrite(backend, MAX_ROUNDS) { remoteFile ->
            val remote = remoteFile?.content?.takeIf(String::isNotBlank)?.let(SyncDocument::decode) ?: SyncDocument()
            // Gist / Gitee：第一次找到（或下面新建）的 ID 记下来，快照跟着新的身份走
            if (remoteFile != null && remoteFile.id.isNotBlank() && acct.backend != SyncBackendKind.WebDav && acct.remoteId != remoteFile.id) {
                acct = saveRemoteId(acct, remoteFile.id)
            }
            val st = files.state()
            val base = if (st.baseIdentity == acct.identity) files.base() else null
            setStatus(SyncStatus.Syncing, "正在合并")

            val prepared = localLock.withLock { prepare(base, remote, enabled, initialChoice, st.deviceId) }
            if (prepared == null) {
                setStatus(SyncStatus.Attention, "云端已经有数据了，选一下怎么合并")
                return@readMergeWrite SyncStep.Stop(SyncRun.Skipped)
            }
            pendingInitial = null
            _state.update { it.copy(initial = null) }

            if (prepared.conflicts.isNotEmpty()) {
                // 有冲突：别的改动已经下载应用了，但不上传，等人处理
                saveConflicts(prepared.conflicts, remote)
                files.saveBase(SyncMerge.baseWhileBlocked(base, remote.sections, prepared.conflicts))
                files.saveState(files.state().copy(baseIdentity = acct.identity, devices = remote.devices, lastError = ""))
                publish()
                setStatus(SyncStatus.Attention, "有 ${prepared.conflicts.size} 处需要你决定，处理前不会上传${_state.value.selfLabel}的改动")
                return@readMergeWrite SyncStep.Stop(SyncRun.Done)
            }
            db.conflicts().clear()

            val me = selfDevice()
            val known = remote.devices.firstOrNull { it.id == me.id }
            val needUpload = remoteFile == null || !SyncMerge.sameSections(prepared.merged, remote.sections) ||
                known == null || known.name != me.name || remote.format < SyncDocument.FORMAT
            if (!needUpload) {
                files.saveBase(prepared.merged)
                finish(acct, remote.devices)
                return@readMergeWrite SyncStep.Stop(SyncRun.Done)
            }
            setStatus(SyncStatus.Syncing, "正在上传")
            val doc = SyncDocument(
                updatedAt = now(),
                updatedBy = me.id,
                devices = (remote.devices.filterNot { it.id == me.id } + me).sortedByDescending { it.lastSyncAt },
                sections = prepared.merged,
            )
            SyncStep.Upload(SyncDocument.encode(doc)) { written ->
                if (written.id.isNotBlank() && acct.backend != SyncBackendKind.WebDav && acct.remoteId != written.id) {
                    acct = saveRemoteId(acct, written.id)
                }
                files.saveBase(prepared.merged)
                finish(acct, doc.devices)
                SyncRun.Done
            }
        }
    }

    private class Prepared(val merged: SyncSections, val conflicts: List<SyncConflict>)

    /**
     * 在 [localLock] 里：记下本机的改动、合并、把结果应用到本机、对齐影子。返回 null 表示第一次合并要等用户选。
     */
    private suspend fun prepare(base: SyncSections?, remote: SyncDocument, enabled: Set<SyncSection>, initialChoice: InitialStrategy?, deviceId: String): Prepared? {
        val current = enabled.associateWith { local.read(it) }
        val shadow = scanLocked(current, base, deviceId)
        val view = SyncMerge.localView(base, shadow, enabled)
        val t = now()
        val result: MergeResult = if (base == null) {
            val localCounts = SyncCounts.of(view)
            val remoteCounts = SyncCounts.of(remote.sections)
            val strategy = initialChoice ?: when {
                remoteCounts.isEmpty || localCounts.isEmpty -> InitialStrategy.Merge
                else -> {
                    val uploader = remote.uploader
                    val prompt = InitialPrompt(uploader?.name ?: "另一台设备", remote.updatedAt, localCounts, remoteCounts)
                    pendingInitial = prompt
                    _state.update { it.copy(initial = prompt) }
                    return null
                }
            }
            when (strategy) {
                InitialStrategy.Merge -> SyncMerge.merge(null, view, remote.sections, enabled, t)
                InitialStrategy.UseRemote -> MergeResult(SyncMerge.useRemote(remote.sections, enabled, t), emptyList())
                InitialStrategy.UseLocal -> MergeResult(SyncMerge.overwriteRemote(view, remote.sections, enabled, t, deviceId), emptyList())
            }
        } else {
            SyncMerge.merge(base, view, remote.sections, enabled, t)
        }
        // 应用到本机，再对齐影子（应用触发的 Flow 变化在影子里已经是同样的内容，不会被当成本机改动）
        val newShadow = shadow.toMutableMap()
        for (s in enabled) {
            val merged = result.merged[s.key].orEmpty()
            val skip = result.conflictKeys(s)
            local.apply(s, merged, current.getValue(s), skip)
            val after = local.read(s)
            newShadow[s.key] = SyncMerge.adopt(newShadow[s.key], after, merged)
        }
        files.saveShadow(newShadow)
        return Prepared(result.merged, result.conflicts)
    }

    /** 记下本机这些分区的改动（影子）。调用方持有 [localLock]。 */
    private suspend fun scanLocked(current: Map<SyncSection, Map<String, LocalItem>>, base: SyncSections?, deviceId: String): SyncSections {
        val shadow = files.shadow().toMutableMap()
        val t = now()
        for ((s, items) in current) {
            shadow[s.key] = SyncMerge.scan(shadow[s.key], items, base?.get(s.key), t, deviceId, local.trimmed(s, items))
        }
        files.saveShadow(shadow)
        return shadow
    }

    /** 观察到改动后记下来；真有内容变化才排一次同步。 */
    private suspend fun scanChanged(sections: Set<SyncSection>) {
        val prefs = files.prefs()
        val account = prefs.account ?: return
        val enabled = sections intersect prefs.sections
        if (enabled.isEmpty()) return
        val changed = localLock.withLock {
            val st = files.state()
            val base = if (st.baseIdentity == account.identity) files.base() else null
            val before = files.shadow()
            val after = scanLocked(enabled.associateWith { local.read(it) }, base, st.deviceId)
            enabled.any { before[it.key] != null && before[it.key] != after[it.key] }
        }
        if (changed) requestSync(delayMs = CHANGE_DELAY_MS)
    }

    private fun saveRemoteId(account: SyncAccount, id: String): SyncAccount {
        val oldIdentity = account.identity
        val updated = account.copy(remoteId = id)
        val prefs = files.prefs()
        if (prefs.account?.identity == oldIdentity) files.savePrefs(prefs.copy(account = updated))
        // 快照跟着走：ID 只是第一次才知道，并没有换文件
        val st = files.state()
        if (st.baseIdentity == oldIdentity) files.saveState(st.copy(baseIdentity = updated.identity))
        publish()
        return updated
    }

    private suspend fun saveConflicts(conflicts: List<SyncConflict>, remote: SyncDocument) {
        val t = now()
        val entities = conflicts.map { c ->
            val who = remote.devices.firstOrNull { it.id == c.remote?.by }?.name ?: remote.uploader?.name ?: "另一台设备"
            SyncConflictEntity(
                id = c.id, section = c.section.key, key = c.key,
                title = local.title(c.section, c.key, c.remote.takeIf { it.present } ?: c.local),
                local = c.local?.let(::encodeRecord), remote = c.remote?.let(::encodeRecord),
                remoteDevice = who, createdAt = t,
            )
        }
        db.conflicts().replaceAll(entities)
    }

    private fun finish(account: SyncAccount, devices: List<SyncDevice>) {
        files.saveState(files.state().copy(baseIdentity = account.identity, lastSyncAt = now(), lastError = "", devices = devices))
        publish()
        setStatus(SyncStatus.Ok, okMessage(now()))
    }

    private fun fail(status: SyncStatus, message: String) {
        files.saveState(files.state().copy(lastError = message))
        publish()
        setStatus(status, message)
    }

    // ------------------------------------------------------------------------------------ 触发

    /** 排一次同步：[delayMs] 后，按「只用 Wi-Fi」选网络约束；连续改动用 REPLACE 合并成一次。 */
    fun requestSync(delayMs: Long, onlyIfStale: Boolean = false) {
        val prefs = files.prefs()
        if (prefs.account == null || !prefs.autoSync) return
        if (onlyIfStale && now() - files.state().lastSyncAt < STALE_MS) return
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (prefs.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        runCatching { WorkManager.getInstance(appContext).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request) }
    }

    /** 观察各仓库：改动后防抖再记录，免得播放时每次存进度都去读一遍。 */
    private fun startObserving() {
        if (observeJob?.isActive == true) return
        val tables = { db: androidx.room.RoomDatabase, map: Map<String, SyncSection> ->
            db.invalidationTracker.createFlow(*map.keys.toTypedArray(), emitInitialState = false).map { changed -> changed.mapNotNull { map[it] }.toSet() }
        }
        val signals: List<Flow<Set<SyncSection>>> = listOf(
            tables(appDb, mapOf("vodCollect" to SyncSection.Favorites, "vodRecord" to SyncSection.History)),
            tables(
                media.db,
                mapOf(
                    "drive" to SyncSection.Drives, "emby_account" to SyncSection.Emby, "library_root" to SyncSection.Roots,
                    "lib_rule" to SyncSection.ScrapeRules, "lib_movie" to SyncSection.ScrapeChoices, "lib_show" to SyncSection.ScrapeChoices,
                    "lib_unmatched" to SyncSection.ScrapeChoices,
                ),
            ),
            sources.subscriptions.drop(1).map { setOf(SyncSection.Configs) },
            userLives.lives.drop(1).map { setOf(SyncSection.Lives) },
            settings.settings.drop(1).map { setOf(SyncSection.Settings) },
            playerSettings.settings.drop(1).map { setOf(SyncSection.Settings) },
        )
        observeJob = scope.launch(Dispatchers.IO) {
            // 先看一遍：影子还没有的分区（刚连上、刚打开某一类）在这里建起来，之后的删除才认得出
            runCatching { scanChanged(files.prefs().sections) }
            merge(*signals.toTypedArray())
                .onEach { dirty.addAll(it) }
                .debounce(OBSERVE_DEBOUNCE_MS)
                .collect {
                    val batch = dirty.toSet()
                    dirty.removeAll(batch)
                    try {
                        scanChanged(batch)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.w(TAG, "记录本机改动失败：${e.message}")
                    }
                }
        }
    }

    /** 应用回到前台时同步一次（距上次超过一分钟）。 */
    private fun watchForeground() {
        val app = appContext as? Application ?: return
        val started = AtomicInteger(0)
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started.getAndIncrement() == 0) scope.launch(Dispatchers.IO) { requestSync(delayMs = 0, onlyIfStale = true) }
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

    // ------------------------------------------------------------------------------------ 状态

    private fun ensureDevice(): SyncLocalState {
        val st = files.state()
        if (st.deviceId.isNotBlank()) return st
        val fresh = st.copy(deviceId = "d-" + UUID.randomUUID().toString().replace("-", "").take(16))
        files.saveState(fresh)
        return fresh
    }

    private fun deviceKind(): String = when {
        appContext.isTelevision() -> "tv"
        appContext.resources.configuration.smallestScreenWidthDp >= 600 -> "tablet"
        else -> "phone"
    }

    private fun selfLabel(kind: String): String = when (kind) {
        "tv" -> "这台电视"
        "tablet" -> "这台平板"
        else -> "这台手机"
    }

    private fun defaultDeviceName(): String =
        Build.MODEL?.takeIf(String::isNotBlank)?.let { model ->
            val maker = Build.MANUFACTURER.orEmpty()
            if (maker.isNotBlank() && !model.startsWith(maker, ignoreCase = true)) "$maker $model" else model
        } ?: selfLabel(deviceKind())

    private fun selfDevice(): SyncDevice {
        val st = files.state()
        return SyncDevice(st.deviceId, st.deviceName.ifBlank { defaultDeviceName() }, deviceKind(), now())
    }

    private fun publish(st: SyncLocalState = files.state(), prefs: SyncPrefs = files.prefs()) {
        val kind = deviceKind()
        val defaultName = defaultDeviceName()
        val account = prefs.account
        // 账号随系统备份迁移过来了、但凭据没有（Keystore 的密钥带不走）：要重新输入
        val hasCredentials = account != null && secrets.load()?.isEmpty == false
        _state.update { s ->
            s.copy(
                prefs = prefs,
                status = when {
                    account == null -> SyncStatus.Off
                    !hasCredentials -> SyncStatus.NeedsCredentials
                    s.status == SyncStatus.Off -> if (st.lastError.isNotBlank()) SyncStatus.Error else if (st.lastSyncAt > 0) SyncStatus.Ok else SyncStatus.Idle
                    else -> s.status
                },
                message = when {
                    account == null -> ""
                    !hasCredentials -> credentialsMessage(account)
                    s.status == SyncStatus.Off -> st.lastError.ifBlank { if (st.lastSyncAt > 0) okMessage(st.lastSyncAt) else "还没有同步过" }
                    else -> s.message
                },
                lastSyncAt = st.lastSyncAt,
                devices = st.devices,
                deviceId = st.deviceId,
                deviceName = st.deviceName.ifBlank { defaultName },
                customDeviceName = st.deviceName,
                defaultDeviceName = defaultName,
                selfLabel = selfLabel(kind),
                hasCredentials = hasCredentials,
            )
        }
    }

    private fun credentialsMessage(account: SyncAccount): String =
        if (account.backend == SyncBackendKind.WebDav) "需要重新输入 WebDAV 密码" else "需要重新输入访问令牌"

    private fun setStatus(status: SyncStatus, message: String) {
        _state.update { it.copy(status = status, message = message) }
    }

    private fun okMessage(at: Long): String = SyncText.synced(at, now()) + "，没有需要处理的事"

    private fun summaryOf(s: SyncUiState): String? {
        val account = s.account ?: return null
        return when {
            s.conflicts > 0 -> "有 ${s.conflicts} 处需要你决定"
            s.initial != null -> "云端已经有数据了，选一下怎么合并"
            s.status == SyncStatus.NeedsCredentials -> credentialsMessage(account)
            s.status == SyncStatus.Syncing -> "正在同步"
            s.status == SyncStatus.Error -> "上次同步没有成功"
            else -> "同步到" + account.shortName
        }
    }

    private fun toUi(e: SyncConflictEntity, s: SyncUiState): SyncConflictUi? {
        val section = SyncSection.of(e.section) ?: return null
        val l = e.local?.let(::decodeRecord)
        val r = e.remote?.let(::decodeRecord)
        val t = now()
        val localWho = s.selfLabel + (l?.effectiveAt?.takeIf { it > 0 }?.let { "，" + SyncText.clock(it, t) }.orEmpty())
        val remoteWho = e.remoteDevice + (r?.effectiveAt?.takeIf { it > 0 }?.let { "，" + SyncText.clock(it, t) }.orEmpty())
        // 配置改地址被记成「修改」：冲突文案和按钮都写「新地址」，不写成笼统的「改过的」（设计稿 S23）
        val localWhat = SyncLocalData.describe(section, l, e.key)
        val remoteWhat = SyncLocalData.describe(section, r, e.key)
        val localNewAddress = section == SyncSection.Configs && localWhat.startsWith("把地址改成了")
        val remoteNewAddress = section == SyncSection.Configs && remoteWhat.startsWith("把地址改成了")
        val (keepLocal, keepRemote) = when {
            !l.present && r.present -> "删除" to
                if (remoteNewAddress) "保留，用${e.remoteDevice}的新地址" else "保留，用${e.remoteDevice}改过的"
            l.present && !r.present -> (if (localNewAddress) "保留，用${s.selfLabel}的新地址" else "保留，用${s.selfLabel}改过的") to "删除"
            else -> "用${s.selfLabel}的" to "用${e.remoteDevice}的"
        }
        return SyncConflictUi(
            id = e.id, section = section, title = e.title,
            localWho = localWho, localWhat = localWhat, localDeleted = !l.present,
            remoteWho = remoteWho, remoteWhat = remoteWhat, remoteDeleted = !r.present,
            keepLocalLabel = keepLocal, keepRemoteLabel = keepRemote,
        )
    }

    private fun describe(e: Throwable): String = when (e) {
        is SyncException -> e.message
        else -> e.message?.takeIf(String::isNotBlank) ?: "同步失败（${e.javaClass.simpleName}）"
    }

    private fun encodeRecord(r: SyncRecord): String = SyncDocument.json.encodeToString(SyncRecord.serializer(), r)

    private fun decodeRecord(s: String): SyncRecord? = runCatching { SyncDocument.json.decodeFromString(SyncRecord.serializer(), s) }.getOrNull()

    companion object {
        private const val TAG = "Sync"
        const val WORK_NAME = "mybox-sync"
        private const val KEY_ALIAS = "mybox_sync_credentials"

        /** 改动后 30 秒同步（设计稿 S23「触发」）。 */
        const val CHANGE_DELAY_MS = 30_000L

        /** 回到前台时距上次同步超过这么久才同步。 */
        private const val STALE_MS = 60_000L

        private const val OBSERVE_DEBOUNCE_MS = 2_000L
        private const val MAX_ROUNDS = 3
    }
}
