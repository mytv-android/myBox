package com.mytv.box.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.mytv.box.BuildConfig
import com.mytv.box.component.DeviceAbi
import com.mytv.box.data.GithubMirror
import com.mytv.box.data.GithubMirrors
import com.mytv.box.data.MirrorRoute
import com.mytv.box.data.SettingsRepository
import com.mytv.box.data.UpdateChannel
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** CI 生成的 update.json（.github/workflows/build.yml，schema = mybox.update）。 */
@Serializable
data class UpdateManifest(
    val schema: String = "",
    val channel: String = "stable",
    val versionCode: Int,
    val versionName: String,
    val tag: String,
    val publishedAt: String = "",
    val minSdk: Int = 24,
    /** 旧格式的默认安装包（以前是通用包）；现在只发单 ABI 包，看 [packages]。 */
    val apk: ApkAsset? = null,
    /** 包名 → ABI（arm64-v8a / armeabi-v7a / x86 / x86_64）→ 安装包。 */
    val packages: Map<String, Map<String, ApkAsset>> = emptyMap(),
    val notes: List<String> = emptyList(),
)

@Serializable
data class ApkAsset(val url: String, val size: Long = 0, val sha256: String) {
    /** 清单里的摘要必须是 64 位十六进制，否则下载到最后也装不上，检查阶段就拒绝。 */
    internal fun hasValidSha256(): Boolean =
        sha256.length == 64 && sha256.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

sealed interface UpdateCheck {
    data object Disabled : UpdateCheck
    data class UpToDate(val latest: UpdateManifest) : UpdateCheck
    data class Available(val manifest: UpdateManifest, val asset: ApkAsset, val releaseUrl: String) : UpdateCheck
}

sealed interface DownloadProgress {
    data class Running(val read: Long, val total: Long) : DownloadProgress
    data class Done(val file: File) : DownloadProgress
}

/** [NeedsPermission] 表示还没拿到「安装未知应用」权限，调用方先把用户带去授权页。 */
enum class InstallResult { Launched, NeedsPermission }

class UpdateRepository(
    private val context: Context,
    private val settings: SettingsRepository,
    okHttp: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val repo = BuildConfig.UPDATE_REPO
    private val dir get() = File(context.filesDir, "updates")

    /**
     * 更新用的客户端：读超时与速度门槛取同一个值——超过 5 秒一个字节都读不到，
     * 这条线路对这次请求就已经没用了，赶紧失败换下一站，而不是干等 30 秒。
     */
    private val http: OkHttpClient = okHttp.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(GithubMirrors.SPEED_GATE_MS, TimeUnit.MILLISECONDS)
        .build()

    private data class Probe(val expiresAt: Long, val mirror: GithubMirror, val forApi: Boolean, val order: List<MirrorRoute>)

    /** 同一目标地址的测速结果缓存 5 分钟；用户换了镜像设置就作废。 */
    private val probeCache = ConcurrentHashMap<String, Probe>()

    /** 调试版的包名带 .debug、用调试签名，装不上正式包，也不该被正式包覆盖，所以不检查。 */
    val enabled: Boolean get() = !BuildConfig.DEBUG

    suspend fun check(channel: UpdateChannel): UpdateCheck = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext UpdateCheck.Disabled
        // 远程镜像清单可能已经过期，顺手补一次；拉不到不影响内置清单。
        GithubMirrors.refreshListIfStale(context)
        val stableUrl = "https://github.com/$repo/releases/latest/download/update.json"
        val manifestUrl = if (channel == UpdateChannel.Dev) latestPrereleaseManifest() ?: stableUrl else stableUrl
        val manifest = fetchManifest(manifestUrl) ?: throw IOException("检查更新失败：所有线路均不可用")
        val releaseUrl = "https://github.com/$repo/releases/tag/${manifest.tag}"
        if (manifest.versionCode <= BuildConfig.VERSION_CODE || manifest.minSdk > Build.VERSION.SDK_INT) {
            return@withContext UpdateCheck.UpToDate(manifest)
        }
        val asset = pickAsset(manifest) ?: throw IOException("更新清单缺少安装包")
        if (asset.url.isBlank() || asset.size <= 0L || !asset.hasValidSha256()) {
            throw IOException("更新清单缺少安装包地址、大小或合法的 SHA-256")
        }
        UpdateCheck.Available(manifest, asset, releaseUrl)
    }

    /**
     * 按正在运行的 ABI 选安装包（32 位用户态的电视盒子装的是 armeabi-v7a 包，就继续更新 armeabi-v7a），
     * 没有再按设备支持的 ABI 顺序找；旧格式的清单才有通用包。
     */
    private fun pickAsset(m: UpdateManifest): ApkAsset? =
        pickAsset(m, context.packageName, DeviceAbi.current(context), Build.SUPPORTED_ABIS.toList())

    /** 测试版：取最新的一个发布（含预发布）里的 update.json。API 也走镜像，直连被限流时仍能查。 */
    private suspend fun latestPrereleaseManifest(): String? = runCatching {
        val apiUrl = "https://api.github.com/repos/$repo/releases?per_page=10"
        val body = fetchText(apiUrl, forApi = true) ?: return@runCatching null
        json.parseToJsonElement(body).jsonArray.asSequence()
            .map { it.jsonObject }
            .filter { it["draft"]?.jsonPrimitive?.content != "true" }
            .firstNotNullOfOrNull { rel ->
                rel["assets"]?.jsonArray?.map { it.jsonObject }
                    ?.firstOrNull { it["name"]?.jsonPrimitive?.content == "update.json" }
                    ?.get("browser_download_url")?.jsonPrimitive?.content
            }
    }.getOrNull()

    fun download(asset: ApkAsset, versionCode: Int): Flow<DownloadProgress> = channelFlow {
        withContext(Dispatchers.IO) {
            if (!enabled) error("调试版不检查更新")
            dir.mkdirs()
            if (asset.size > 0 && dir.usableSpace < asset.size + 8L * 1024 * 1024) {
                throw IOException("存储空间不足，至少需要 ${asset.size / 1024 / 1024} MB 可用空间")
            }
            val target = File(dir, "myBox-$versionCode.apk")
            val part = File(dir, target.name + ".part")
            dir.listFiles()?.filter { it.name != target.name && it.name != part.name }?.forEach { it.delete() }
            if (target.isFile && runCatching { verifyApk(target, asset) }.isSuccess) {
                send(DownloadProgress.Done(target)); return@withContext
            }
            target.delete()
            var lastError: IOException? = null
            for (route in mirrorOrder(asset.url)) {
                val url = route.urlFor(asset.url) ?: continue
                try {
                    downloadFrom(url, part, asset) { read, total -> trySend(DownloadProgress.Running(read, total)) }
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    verifyApk(target, asset)
                    send(DownloadProgress.Done(target))
                    return@withContext
                } catch (error: IOException) {
                    part.delete()
                    target.delete()
                    Log.w(TAG, "更新包下载失败（${route.label}）", error)
                    lastError = IOException("线路 ${route.label}：${error.message ?: "下载失败"}", error)
                }
            }
            throw lastError ?: IOException("下载失败：所有线路均不可用")
        }
    }.flowOn(Dispatchers.IO)

    /** 从单个线路下载更新包；读到一半停住由读超时和速度门槛负责踢掉，调用方换下一条线路。 */
    private suspend fun downloadFrom(
        url: String,
        target: File,
        asset: ApkAsset,
        onProgress: (Long, Long) -> Unit,
    ) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("下载失败（HTTP ${response.code}）")
            val body = response.body
            val total = asset.size.takeIf { it > 0 } ?: body.contentLength()
            var copied = 0L
            var lastEmit = 0L
            val gateBytes = minOf(
                GithubMirrors.SPEED_GATE_MIN_BYTES,
                if (total > 0) total else GithubMirrors.SPEED_GATE_MIN_BYTES,
            )
            val gateDeadline = System.currentTimeMillis() + GithubMirrors.SPEED_GATE_MS
            target.outputStream().use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        copied += read
                        if (copied - lastEmit > 256 * 1024 || (total > 0 && copied >= total)) {
                            lastEmit = copied
                            onProgress(copied, total)
                        }
                        if (copied < gateBytes && System.currentTimeMillis() > gateDeadline) {
                            throw IOException(
                                "前 ${GithubMirrors.SPEED_GATE_MS / 1000} 秒只下载了 ${copied / 1024} KB，低于速度门槛",
                            )
                        }
                    }
                }
            }
            if (asset.size > 0 && copied != asset.size) throw IOException("下载大小与更新清单不一致")
        }
    }

    /**
     * GitHub 直连在国内经常超时，内置多个加速镜像 + 源站直连兜底。
     * 并发测速后按耗时升序使用，测速结果缓存 5 分钟；不可达的线路留在末尾作为兜底。
     *
     * 线路顺序见 [GithubMirrors]：内置一份，运行时再与 gitee `my-mirror` 的最新清单合并，
     * 铁律是「镜像 / 国内直连优先，raw 最后兜底」。
     */
    private suspend fun probeMirrors(target: String, routes: List<MirrorRoute>): List<MirrorRoute> = coroutineScope {
        val results = routes.map { route ->
            async {
                val url = route.urlFor(target)
                val startedAt = System.nanoTime()
                val reachable = if (url == null) {
                    false
                } else withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    try {
                        val request = Request.Builder()
                            .url(url)
                            .head()
                            .header("User-Agent", USER_AGENT)
                            .build()
                        http.newCall(request).execute().use { it.isSuccessful || it.code == 405 }
                    } catch (_: Exception) {
                        false
                    }
                }
                route to if (reachable == true) System.nanoTime() - startedAt else Long.MAX_VALUE
            }
        }.awaitAll()
        results.sortedWith(compareBy({ it.second }, { it.first.label })).map { it.first }
    }

    private suspend fun mirrorOrder(target: String, forApi: Boolean = false): List<MirrorRoute> {
        val now = System.currentTimeMillis()
        val selected = settings.settings.first().githubMirror
        probeCache[target]
            ?.takeIf { now < it.expiresAt && it.mirror == selected && it.forApi == forApi }
            ?.let { return it.order }
        return probeMirrors(target, GithubMirrors.candidates(context, target, selected, forApi)).let { order ->
            if (probeCache.size > 16) probeCache.keys.removeIf { key -> probeCache[key]?.let { now >= it.expiresAt } ?: true }
            probeCache[target] = Probe(now + PROBE_TTL_MS, selected, forApi, order)
            order
        }
    }

    /** 依次尝试各线路，返回第一个能解析且 schema 正确的更新清单。 */
    private suspend fun fetchManifest(target: String): UpdateManifest? {
        for (route in mirrorOrder(target)) {
            val url = route.urlFor(target) ?: continue
            val body = fetchOne(url) ?: continue
            val manifest = runCatching { json.decodeFromString(UpdateManifest.serializer(), body) }.getOrNull() ?: continue
            if (manifest.schema == MANIFEST_SCHEMA) return manifest
        }
        return null
    }

    /** 按线路顺序取一段文本；[forApi] 时只用能代理 `api.github.com` 的线路。 */
    private suspend fun fetchText(target: String, forApi: Boolean = false): String? {
        for (route in mirrorOrder(target, forApi)) {
            val url = route.urlFor(target) ?: continue
            fetchOne(url)?.let { return it }
        }
        return null
    }

    private fun fetchOne(url: String): String? = try {
        val request = Request.Builder()
            .url(url)
            .header("Cache-Control", "no-cache")
            .header("User-Agent", USER_AGENT)
            .build()
        http.newCall(request).execute().use { response ->
            if (response.isSuccessful) response.body.string() else null
        }
    } catch (_: Exception) {
        null
    }

    /** 提交安装前重新校验：缓存文件可能被替换，进程也可能在检查之后重启过。 */
    internal fun verifyApk(file: File, asset: ApkAsset) {
        if (!file.isFile || file.length() <= 0L) throw IOException("更新包不存在或为空")
        if (asset.size > 0 && file.length() != asset.size) {
            throw IOException("更新包大小与发布清单不一致，已拒绝安装")
        }
        if (!sha256(file).equals(asset.sha256, ignoreCase = true)) {
            throw IOException("更新包 SHA-256 校验失败，已拒绝安装")
        }
        val archive = runCatching {
            context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        }.getOrNull() ?: return
        val archiveApplication = archive.applicationInfo ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            archiveApplication.minSdkVersion > Build.VERSION.SDK_INT
        ) {
            throw IOException("更新包需要 Android ${archiveApplication.minSdkVersion} 或更高版本")
        }
    }

    fun canInstall(): Boolean = UpdateInstallPolicy.canInstallPackages(context)

    fun silentInstallExpected(): Boolean = UpdateInstallPolicy.silentInstallExpected(context)

    /** 走系统 PackageInstaller 会话安装。APK 字节直接写入私有 session，不依赖 ROM 支持 APK Intent。 */
    suspend fun install(file: File, asset: ApkAsset): InstallResult = withContext(Dispatchers.IO) {
        if (!canInstall()) return@withContext InstallResult.NeedsPermission
        verifyApk(file, asset)
        commitInstallSession(file)
        InstallResult.Launched
    }

    /**
     * 走系统 PackageInstaller 会话安装。APK 字节直接写入私有 session，不经过 FileProvider，
     * 也不依赖 ROM 是否注册 ACTION_VIEW / ACTION_INSTALL_PACKAGE。
     */
    private fun commitInstallSession(file: File) {
        val installer = context.packageManager.packageInstaller
        // 上次等待确认时进程被杀，session 仍归系统所有；开新安装前先清掉遗留会话。
        installer.mySessions.forEach { session ->
            runCatching { installer.abandonSession(session.sessionId) }
                .onFailure { Log.w(TAG, "清理遗留安装会话失败", it) }
        }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setInstallReason(PackageManager.INSTALL_REASON_USER)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // 只是请求；不是 installer of record 或 OEM 强制确认时仍会回调 PENDING_USER_ACTION。
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
            }
        }
        var sessionId = -1
        var committed = false
        try {
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                file.inputStream().use { input ->
                    session.openWrite("base.apk", 0, file.length()).use { output ->
                        input.copyTo(output, 64 * 1024)
                        output.flush()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) session.fsync(output)
                    }
                }
                session.commit(InstallStatusReceiver.resultPendingIntent(context, sessionId).intentSender)
                committed = true
            }
        } catch (error: Exception) {
            // commit 成功后 session 归系统所有，即使 close 失败也不能再 abandon。
            if (sessionId >= 0 && !committed) runCatching { installer.abandonSession(sessionId) }
            throw error
        }
    }

    /**
     * 打开“安装未知应用”授权页。各 ROM 的设置页面不一样，按带包名的专用页 → 不带包名的同名页
     * → 应用详情页逐级退；全部没有时由调用方导出更新包并提示手动安装。
     */
    suspend fun openInstallPermissionSettings(): Boolean {
        for (intent in installPermissionIntents()) {
            if (tryStartActivity(intent)) return true
        }
        return false
    }

    private fun installPermissionIntents(): List<Intent> {
        val packageUri = Uri.parse("package:${context.packageName}")
        fun setting(action: String, data: Uri?) = Intent(action, data).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents += setting(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri)
            intents += setting(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, null)
        }
        intents += setting(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        return intents
    }

    private fun tryStartActivity(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (error: Exception) {
        Log.w(TAG, "打开 ${intent.action} 失败", error)
        false
    }

    /** 把更新包复制到外部目录供文件管理器安装，返回路径；失败返回 null。 */
    suspend fun exportForManualInstall(file: File): String? = withContext(Dispatchers.IO) {
        try {
            val directory = context.getExternalFilesDir(null) ?: context.filesDir
            val target = File(directory, file.name)
            file.copyTo(target, overwrite = true)
            target.absolutePath
        } catch (error: Exception) {
            Log.w(TAG, "导出更新包失败", error)
            null
        }
    }

    /** 自更新完成、新进程起来后删掉已经装过的安装包。 */
    fun cleanUpDownloads() {
        runCatching { dir.listFiles()?.forEach { it.delete() } }
    }

    companion object {
        private const val TAG = "UpdateRepository"
        private const val MANIFEST_SCHEMA = "mybox.update"
        private const val USER_AGENT = "myBox-Android"
        private const val PROBE_TTL_MS = 5 * 60 * 1000L
        private const val PROBE_TIMEOUT_MS = 3_000L

        internal fun pickAsset(m: UpdateManifest, packageName: String, runningAbi: String, supportedAbis: List<String>): ApkAsset? {
            val byAbi = m.packages[packageName].orEmpty()
            return byAbi[runningAbi] ?: supportedAbis.firstNotNullOfOrNull { byAbi[it] } ?: byAbi["universal"] ?: m.apk
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
