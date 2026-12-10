package com.github.mytv.box.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.component.DeviceAbi
import com.github.mytv.box.data.GithubMirror
import com.github.mytv.box.data.GithubMirrors
import com.github.mytv.box.data.MirrorRoute
import com.github.mytv.box.data.SettingsRepository
import com.github.mytv.box.data.UpdateChannel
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
    data class Available(
        val manifest: UpdateManifest,
        val asset: ApkAsset,
        val releaseUrl: String,
        /** 按本机 ABI 选中的安装包（arm64-v8a / universal …）；旧格式清单可能为空。 */
        val abi: String? = null,
    ) : UpdateCheck
}

sealed interface DownloadProgress {
    data class Running(val read: Long, val total: Long) : DownloadProgress
    /** 字节已经下完，正在校验 SHA-256、大小和最低系统版本（设计稿 S22「校验」状态）。 */
    data object Verifying : DownloadProgress
    data class Done(val file: File) : DownloadProgress
}

/** 一条镜像线路的测速结果（设计稿 S22「镜像逐线路延迟表」）。 */
data class MirrorLatency(
    val id: String,
    val label: String,
    /** null = 这次没测到（超时或地址不适用）。 */
    val latencyMs: Long?,
    /** 能不能代理检查更新的请求；false 时只加速安装包下载。 */
    val canCheckUpdates: Boolean,
    val canDownload: Boolean,
    val timedOut: Boolean = false,
)

/** [NeedsPermission] 表示系统安装器要求授权；[NoInstaller] 表示会话和 Intent 都起不来。 */
enum class InstallResult { Launched, NeedsPermission, NoInstaller }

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
        val manifest = fetchManifest(manifestUrl(channel)) ?: throw IOException("检查更新失败：所有线路均不可用")
        val releaseUrl = "https://github.com/$repo/releases/tag/${manifest.tag}"
        if (manifest.versionCode <= BuildConfig.VERSION_CODE || manifest.minSdk > Build.VERSION.SDK_INT) {
            return@withContext UpdateCheck.UpToDate(manifest)
        }
        val asset = pickAsset(manifest) ?: throw IOException("更新清单缺少安装包")
        if (asset.url.isBlank() || asset.size <= 0L || !asset.hasValidSha256()) {
            throw IOException("更新清单缺少安装包地址、大小或合法的 SHA-256")
        }
        UpdateCheck.Available(manifest, asset, releaseUrl, pickAbi(manifest))
    }

    /**
     * 清单地址（设计稿 S22）：正式版读 `releases/latest/download/update.json`；
     * 测试版读滚动标签 `beta` 下的同名文件。只认清单，不调 GitHub API，避免未登录时被限流。
     */
    fun manifestUrl(channel: UpdateChannel): String = when (channel) {
        UpdateChannel.Dev -> "https://github.com/$repo/releases/download/beta/update.json"
        else -> "https://github.com/$repo/releases/latest/download/update.json"
    }

    /** 按本机 ABI 选中的安装包名，用于更新卡片上的「适合这台设备的 … 安装包」。 */
    private fun pickAbi(m: UpdateManifest): String? {
        val byAbi = m.packages[context.packageName].orEmpty()
        if (byAbi.isEmpty()) return null
        val running = DeviceAbi.current(context)
        if (running in byAbi) return running
        return Build.SUPPORTED_ABIS.firstOrNull { it in byAbi } ?: "universal".takeIf { it in byAbi }
    }

    /**
     * 按正在运行的 ABI 选安装包（32 位用户态的电视盒子装的是 armeabi-v7a 包，就继续更新 armeabi-v7a），
     * 没有再按设备支持的 ABI 顺序找；旧格式的清单才有通用包。
     */
    private fun pickAsset(m: UpdateManifest): ApkAsset? =
        pickAsset(m, context.packageName, DeviceAbi.current(context), Build.SUPPORTED_ABIS.toList())

    /**
     * 下载并校验安装包。`.part` 文件保留在私有目录里跨进程续传（设计稿 S22）：
     * 同一条线路断开时用 `Range` 续传，换线路也从已有字节继续；只有用户取消才删掉半截文件。
     */
    fun download(asset: ApkAsset, versionCode: Int): Flow<DownloadProgress> = channelFlow {
        withContext(Dispatchers.IO) {
            if (!enabled) error("调试版不检查更新")
            dir.mkdirs()
            val target = File(dir, "myBox-$versionCode.apk")
            val part = File(dir, target.name + ".part")
            val already = if (part.isFile) part.length() else 0L
            if (asset.size > 0 && dir.usableSpace < (asset.size - already).coerceAtLeast(0) + 8L * 1024 * 1024) {
                throw IOException("存储空间不足，至少需要 ${asset.size / 1024 / 1024} MB 可用空间")
            }
            // 只清理别的版本；当前版本的 target / part 留着续传
            dir.listFiles()?.filter { it.name != target.name && it.name != part.name }?.forEach { it.delete() }
            if (target.isFile && runCatching { verifyApk(target, asset) }.isSuccess) {
                send(DownloadProgress.Done(target)); return@withContext
            }
            target.delete()
            var lastError: IOException? = null
            // 上次进程被杀时 .part 可能已经完整，只差校验与改名
            if (part.isFile && asset.size > 0 && part.length() == asset.size) {
                try {
                    send(DownloadProgress.Verifying)
                    verifyApk(part, asset)
                    promote(part, target)
                    send(DownloadProgress.Done(target))
                    return@withContext
                } catch (error: IOException) {
                    Log.w(TAG, "已有的半截文件校验失败，重新下载", error)
                    part.delete()
                }
            }
            for (route in mirrorOrder(asset.url)) {
                val url = route.urlFor(asset.url) ?: continue
                try {
                    downloadFrom(url, part, asset) { read, total -> trySend(DownloadProgress.Running(read, total)) }
                    send(DownloadProgress.Verifying)
                    verifyApk(part, asset)
                    promote(part, target)
                    send(DownloadProgress.Done(target))
                    return@withContext
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    // 用户取消：由调用方删除 .part（见 [deletePartial]），这里不动
                    throw cancelled
                } catch (error: IOException) {
                    // 保留 .part：下一条线路或下次进入继续用 Range 续传
                    Log.w(TAG, "更新包下载失败（${route.label}）", error)
                    lastError = IOException("线路 ${route.label}：${error.message ?: "下载失败"}", error)
                }
            }
            throw lastError ?: IOException("下载失败：所有线路均不可用")
        }
    }.flowOn(Dispatchers.IO)

    private fun promote(part: File, target: File) {
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    /** 正在下载的 `.part` 文件；用户取消时删掉它。 */
    fun deletePartial(versionCode: Int) {
        File(dir, "myBox-$versionCode.apk.part").delete()
    }

    /** 从单个线路下载更新包；读到一半停住由读超时和速度门槛负责踢掉，调用方换下一条线路。 */
    private suspend fun downloadFrom(
        url: String,
        part: File,
        asset: ApkAsset,
        onProgress: (Long, Long) -> Unit,
    ) {
        // 已有字节决定 Range 起点；服务端不支持 Range 返回 200 时改为从头写
        val offset = if (part.isFile) part.length() else 0L
        if (asset.size > 0 && offset >= asset.size) {
            if (offset == asset.size) return
            part.delete()
        }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 416 && asset.size > 0 && offset == asset.size) return
            if (!response.isSuccessful) throw IOException("下载失败（HTTP ${response.code}）")
            val body = response.body
            val append = offset > 0 && response.code == 206
            if (!append && offset > 0) part.delete()
            val start = if (append) offset else 0L
            val total = asset.size.takeIf { it > 0 }
                ?: (body.contentLength().takeIf { it > 0 }?.plus(start) ?: 0)
            var copied = start
            var lastEmit = start
            val gateBytes = minOf(
                GithubMirrors.SPEED_GATE_MIN_BYTES,
                if (total > 0) (total - start).coerceAtLeast(0) else GithubMirrors.SPEED_GATE_MIN_BYTES,
            )
            val gateDeadline = System.currentTimeMillis() + GithubMirrors.SPEED_GATE_MS
            java.io.FileOutputStream(part, append).use { output ->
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
                        if (copied - start < gateBytes && System.currentTimeMillis() > gateDeadline) {
                            throw IOException(
                                "前 ${GithubMirrors.SPEED_GATE_MS / 1000} 秒只下载了 ${(copied - start) / 1024} KB，低于速度门槛",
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

    /**
     * 镜像逐线路延迟表（设计稿 S22）：同时向所有线路发 HEAD，3 秒超时，按延迟排序。
     * 手动选的线路排第一；只代理 raw 的线路在这里标成不能下安装包。重新测速就是再调一次。
     */
    suspend fun mirrorTable(channel: UpdateChannel): List<MirrorLatency> = coroutineScope {
        GithubMirrors.refreshListIfStale(context)
        val target = manifestUrl(channel)
        val selected = settings.settings.first().githubMirror
        val routes = GithubMirrors.routes(context).let { all ->
            if (selected == GithubMirror.Auto) all
            else all.sortedBy { if (it.id == selected.id) 0 else 1 }
        }
        routes.map { route ->
            async {
                val url = route.urlFor(target)
                if (url == null) {
                    MirrorLatency(route.id, route.label, null, canCheckUpdates = false, canDownload = false)
                } else {
                    val startedAt = System.nanoTime()
                    var timedOut = false
                    val reachable = withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                        try {
                            val request = Request.Builder().url(url).head().header("User-Agent", USER_AGENT).build()
                            http.newCall(request).execute().use { it.isSuccessful || it.code == 405 }
                        } catch (_: Exception) {
                            false
                        }
                    }
                    if (reachable == null) timedOut = true
                    val latency = if (reachable == true) (System.nanoTime() - startedAt) / 1_000_000 else null
                    MirrorLatency(
                        route.id, route.label, latency,
                        canCheckUpdates = route.proxiesApi, canDownload = true, timedOut = timedOut,
                    )
                }
            }
        }.awaitAll().sortedWith(
            // 手动选的线路永远排第一，其余按延迟排序
            compareBy({ if (selected != GithubMirror.Auto && it.id == selected.id) 0 else 1 }, { it.latencyMs ?: Long.MAX_VALUE }, { it.label }),
        )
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

    /**
     * 安装（设计稿 S22）：不提前用 `canRequestPackageInstalls()` 判断——不少电视盒子永远返回 false，
     * 其实系统安装器能用。先真的走 PackageInstaller 会话；会话起不来再退回 ACTION_VIEW / ACTION_INSTALL_PACKAGE。
     */
    suspend fun install(file: File, asset: ApkAsset): InstallResult = withContext(Dispatchers.IO) {
        verifyApk(file, asset)
        try {
            commitInstallSession(file)
            return@withContext InstallResult.Launched
        } catch (error: Exception) {
            Log.w(TAG, "PackageInstaller 会话起不来，改用安装 Intent", error)
        }
        if (launchApkIntent(file)) return@withContext InstallResult.Launched
        // 都没有：没授权时让调用方去授权页；已授权还是不行就是这 ROM 没有可用安装器
        if (UpdateInstallPolicy.canInstallPackages(context)) InstallResult.NoInstaller else InstallResult.NeedsPermission
    }

    /**
     * Action 回退：用 FileProvider 的 content:// + 读权限 + clipData 拉起系统安装器。
     * FileProvider 只暴露了 cache 下的 updates 目录，所以先复制一份校验过的包。
     */
    private fun launchApkIntent(file: File): Boolean {
        val safe = providerCopy(file) ?: return false
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", safe)
        }.getOrNull() ?: return false
        val clip = android.content.ClipData.newRawUri("myBox update", uri)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(flags)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            .apply { clipData = clip }
        if (tryStartActivity(view)) return true
        val install = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setData(uri)
            .addFlags(flags)
            .putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            .putExtra(Intent.EXTRA_RETURN_RESULT, false)
            .apply { clipData = clip }
        return tryStartActivity(install)
    }

    /** FileProvider 只声明了 cache/updates：把校验过的包复制过去，供安装 Intent / 文件管理器打开。 */
    private fun providerCopy(file: File): File? = runCatching {
        val safeDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val out = File(safeDir, file.name)
        if (!out.isFile || out.length() != file.length()) file.copyTo(out, overwrite = true)
        out
    }.getOrNull()

    /** 「用文件管理器打开」：同样的 content:// 地址，交给系统文件管理器。复制可能很大，放到 IO 线程。 */
    suspend fun openInFileManager(file: File): Boolean = withContext(Dispatchers.IO) {
        val safe = providerCopy(file) ?: return@withContext false
        val uri = runCatching {
            androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", safe)
        }.getOrNull() ?: return@withContext false
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            .apply { clipData = android.content.ClipData.newRawUri("myBox update", uri) }
        tryStartActivity(intent)
    }

    /** 有 U 盘（可移动卷）时它的应用私有目录；没有返回空。 */
    fun usbTargets(): List<File> = runCatching {
        val dirs = context.getExternalFilesDirs(null).orEmpty().filterNotNull()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val volumes = context.getSystemService(android.os.storage.StorageManager::class.java)
                ?.storageVolumes.orEmpty().filter { it.isRemovable }
            volumes.mapNotNull { it.directory }.flatMap { vol -> dirs.filter { d -> d.path.startsWith(vol.path) } }
        } else {
            // 老系统没有 StorageVolume.directory：第二块起当作可移动卷
            dirs.drop(1)
        }
    }.getOrDefault(emptyList())

    /** 导出到 U 盘（设计稿 S22「电视上的退路」）；返回保存路径。 */
    suspend fun exportToUsb(file: File): String? = withContext(Dispatchers.IO) {
        usbTargets().firstOrNull()?.let { dir ->
            runCatching {
                dir.mkdirs()
                val target = File(dir, file.name)
                file.copyTo(target, overwrite = true)
                target.absolutePath
            }.getOrNull()
        }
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
        private const val APK_MIME = "application/vnd.android.package-archive"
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
