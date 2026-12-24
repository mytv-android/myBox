package com.github.mytv.box.component

import android.annotation.SuppressLint
import android.content.Context
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.data.GithubMirror
import com.github.mytv.box.data.GithubMirrors
import com.github.mytv.box.data.MirrorRoute
import com.github.mytv.box.diag.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.withLock

/**
 * 运行组件的下载、校验、安装与删除。
 *
 * 目录：`files/components/`
 * - `installed.json`：已安装的版本；`manifest.json`：最近一次拿到的清单；
 * - `<id>/<compat>-r<revision>-<abi>/component.apk`（只读，Python 组件从这里加载 dex 与 assets）与 `lib/` 下的 .so；
 * - `python/data/`：Python 运行时解压出来的标准库、pip 包（删除组件时一起删）。
 *
 * 阻塞方法（`*Blocking`）给爬虫、BT 引擎在 IO 线程里按需调用；界面用挂起方法。同一个组件同时只有一个下载。
 */
class ComponentManager(
    context: Context,
    okHttp: OkHttpClient,
    private val scope: CoroutineScope,
    /** 组件与清单所在的目录地址（默认 GitHub Releases 的 components 标签；测试时指向本地服务）。 */
    componentsUrl: String = BuildConfig.COMPONENTS_URL,
    /** 本进程运行的 ABI：组件按它下载。 */
    val abi: String = DeviceAbi.current(context),
    /**
     * 同一地址的备用线路。GitHub 的发布资产会重定向到 `release-assets.githubusercontent.com`，
     * 这个域在国内常被劫持或 TLS 拦截（表现为证书链校验失败、超时），所以与「检查更新」共用
     * 同一份镜像清单：镜像优先、直连兜底。本地 / 自建组件地址不走镜像。
     */
    private val mirrorRoutes: (String) -> List<MirrorRoute> = { target ->
        if (target.startsWith(GITHUB_URL_PREFIX)) {
            runCatching { GithubMirrors.candidates(context.applicationContext, target, GithubMirror.Auto) }
                .getOrDefault(emptyList())
        } else {
            emptyList()
        }
    },
) {

    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val root = File(app.filesDir, "components")
    private val installedFile = File(root, "installed.json")
    private val manifestFile = File(root, "manifest.json")
    private val baseUrl = componentsUrl.let { if (it.endsWith("/")) it else "$it/" }

    /** 下载不进 HTTP 缓存（几十 MB），读超时放宽；镜像可能不可达，连接超时收紧一点，别让一条线路拖太久。 */
    private val http = okHttp.newBuilder().cache(null).connectTimeout(8, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()

    /**
     * 只在正常线路都因证书校验失败时才用来下载**组件文件**：网络被劫持时仍能把文件拿回来，
     * 但内容必须与清单里的 SHA-256 一致才算数。清单（[refreshBlocking]）永远走 [http]，不受影响——
     * 清单是信任根，忽略证书就等于允许别人同时伪造清单和文件。
     */
    private val insecureHttp: OkHttpClient by lazy { buildInsecureHttp() }

    @SuppressLint("TrustAllX509TrustManager")
    private fun buildInsecureHttp(): OkHttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val socketFactory = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAll), null)
        }.socketFactory
        return http.newBuilder()
            .sslSocketFactory(socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    private val locks = RuntimeComponent.entries.associateWith { ReentrantLock() }
    private val calls = ConcurrentHashMap<RuntimeComponent, Call>()
    private val cancelled: MutableSet<RuntimeComponent> = ConcurrentHashMap.newKeySet()

    private val installed = MutableStateFlow(readInstalled())
    private val manifest = MutableStateFlow(readCachedManifest())
    private val tasks = MutableStateFlow<Map<RuntimeComponent, ComponentTask>>(emptyMap())
    private val loaded = MutableStateFlow<Set<RuntimeComponent>>(emptySet())

    /** 正在下载 / 校验 / 失败的组件（全局进度条用）。 */
    val activity: StateFlow<Map<RuntimeComponent, ComponentTask>> = tasks

    val status: StateFlow<List<ComponentStatus>> =
        combine(installed, manifest, tasks, loaded) { inst, m, t, l -> snapshot(inst, m, t, l) }
            .stateIn(scope, SharingStarted.Eagerly, snapshot(installed.value, manifest.value, tasks.value, loaded.value))

    init {
        scope.launch(Dispatchers.IO) {
            runCatching { housekeeping() }
            // 一天内拿过清单就不再拿；设置页打开时会再刷新
            if (System.currentTimeMillis() - manifestFile.lastModified() > TimeUnit.HOURS.toMillis(24)) runCatching { refreshBlocking() }
        }
    }

    private fun snapshot(
        inst: Map<String, InstalledComponent>,
        m: ComponentsManifest?,
        t: Map<RuntimeComponent, ComponentTask>,
        l: Set<RuntimeComponent>,
    ): List<ComponentStatus> = RuntimeComponent.entries.map { c ->
        ComponentStatus(c, inst[c.key]?.takeIf { it.compat == c.compat && it.abi == abi }, m?.latest(c, abi), c in l, t[c])
    }

    // ---- 查询 ---------------------------------------------------------------------------------

    /** 已安装且文件完整的组件；没有时返回 null。 */
    fun current(c: RuntimeComponent): InstalledFiles? {
        val record = installed.value[c.key]?.takeIf { it.compat == c.compat && it.abi == abi } ?: return null
        return InstalledFiles(record, File(root, "${c.key}/${record.dir}")).takeIf { it.isComplete }
    }

    /** Python 运行时的数据目录（解压的标准库、pip 包、SharedPreferences 之外的文件）。 */
    fun dataDir(c: RuntimeComponent): File = File(root, "${c.key}/data").apply { mkdirs() }

    fun isLoaded(c: RuntimeComponent): Boolean = c in loaded.value

    /** 加载了组件（dex / 原生库进了进程）之后调用：之后不能删除，更新要重启生效。 */
    fun markLoaded(c: RuntimeComponent) = loaded.update { it + c }

    // ---- 按需加载（阻塞，IO 线程） ---------------------------------------------------------------

    /** 确保组件已安装（没装就下载），返回安装位置。 */
    fun ensureBlocking(c: RuntimeComponent): InstalledFiles = current(c) ?: installBlocking(c, update = false)

    /** 确保组件已安装并返回其中的原生库，同时记为已加载（调用方随后 System.load）。 */
    fun libraryBlocking(c: RuntimeComponent, name: String): File {
        val files = ensureBlocking(c)
        val lib = File(files.libDir, name)
        if (!lib.isFile) throw ComponentException("${c.title} 组件里没有 $name")
        markLoaded(c)
        return lib
    }

    /** 拉取最新清单（失败抛出），成功后缓存。镜像可能返回错误页，解析不出清单就换下一条线路。 */
    fun refreshBlocking(): ComponentsManifest {
        var last: Exception? = null
        for (candidate in candidateUrls(baseUrl + "components.json", manifest.value?.mirrors.orEmpty())) {
            try {
                val text = fetchText(candidate)
                val m = json.decodeFromString(ComponentsManifest.serializer(), text)
                if (m.schema.isNotEmpty() && m.schema != ComponentsManifest.SCHEMA) throw ComponentException("组件清单格式不对（${m.schema}）")
                root.mkdirs()
                writeAtomic(manifestFile, text)
                manifest.value = m
                return m
            } catch (e: Exception) {
                last = e
            }
        }
        throw ComponentException(last?.message ?: "拿不到组件清单", last)
    }

    /**
     * 下载并安装 [c]。[update] = false 时已经装好就直接返回；= true 时装清单里更新的 revision
     * （正在使用的组件新版本下次启动生效）。
     *
     * 按需安装时本机已有的清单里有能用的版本就直接下载，不先重新拉清单：线路不好时光拉清单就要一两分钟。
     * 下载失败（文件可能已被新 revision 换掉）再拉最新清单重试一次。
     */
    fun installBlocking(c: RuntimeComponent, update: Boolean): InstalledFiles {
        val lock = locks.getValue(c)
        lock.withLock {
            if (!update) current(c)?.let { return it }
            cancelled.remove(c)
            setTask(c, ComponentTask.Downloading(0, 0))
            try {
                val cached = manifest.value?.takeIf { !update && it.latest(c, abi) != null }
                var cachedFailure: Exception? = null
                if (cached != null) {
                    try {
                        return installFrom(cached, c, update = false)
                    } catch (e: Exception) {
                        if (c in cancelled) throw e
                        cachedFailure = e
                        AppLog.w("Component", "${c.title} 按已有清单安装失败，拉最新清单重试：${e.message}")
                        setTask(c, ComponentTask.Downloading(0, 0))
                    }
                }
                val m = runCatching { refreshBlocking() }.getOrElse { e ->
                    cachedFailure?.let { throw it }
                    manifest.value ?: throw ComponentException("拿不到组件清单：${e.message ?: e.javaClass.simpleName}", e)
                }
                return installFrom(m, c, update)
            } catch (e: Throwable) {
                if (c in cancelled) {
                    clearTask(c)
                    throw ComponentException("已取消下载 ${c.title}", e)
                }
                val message = e.message ?: e.javaClass.simpleName
                setTask(c, ComponentTask.Failed(message))
                throw e as? ComponentException ?: ComponentException("${c.title} 安装失败：$message", e)
            }
        }
    }

    /** 按清单 [m] 下载、校验、解压并登记 [c]；调用方持有这个组件的锁。 */
    private fun installFrom(m: ComponentsManifest, c: RuntimeComponent, update: Boolean): InstalledFiles {
        val release = m.latest(c, abi)
            ?: throw ComponentException("发布页里还没有本机（$abi）能用的 ${c.title}（${c.compat}）")
        if (update) current(c)?.takeIf { it.record.revision >= release.revision }?.let { clearTask(c); return it }
        val file = release.files.getValue(abi)
        val dirName = "${release.compat}-r${release.revision}-$abi"
        val componentDir = File(root, c.key)
        val staging = File(componentDir, ".staging").apply { forceDelete(); mkdirs() }
        val apk = File(staging, "component.apk")
        download(c, m, file, apk)
        setTask(c, ComponentTask.Verifying)
        ComponentVerifier.extractLibraries(apk, abi, File(staging, "lib"))
        apk.setReadOnly() // Android 14 起动态加载的 dex 必须只读
        val target = File(componentDir, dirName)
        target.forceDelete()
        if (!staging.renameTo(target)) throw ComponentException("无法写入 ${target.path}")
        val record = InstalledComponent(
            id = c.key, compat = release.compat, revision = release.revision, version = release.version,
            abi = abi, dir = dirName, size = file.size, installedAt = System.currentTimeMillis(),
        )
        saveInstalled(c, record)
        if (c !in loaded.value) removeStale(c)
        clearTask(c)
        return InstalledFiles(record, target)
    }

    // ---- 界面操作 ----------------------------------------------------------------------------

    suspend fun refresh(): Result<ComponentsManifest> = withContext(Dispatchers.IO) { runCatching { refreshBlocking() } }

    /** 清单超过 [maxAgeMs] 没取过就取一次（失败忽略，沿用缓存）。 */
    suspend fun refreshIfStale(maxAgeMs: Long = TimeUnit.MINUTES.toMillis(10)) {
        withContext(Dispatchers.IO) {
            if (manifest.value == null || System.currentTimeMillis() - manifestFile.lastModified() > maxAgeMs) runCatching { refreshBlocking() }
        }
    }

    /** 下载（未安装）或更新（已安装且有新 revision）。 */
    fun install(c: RuntimeComponent) {
        scope.launch(Dispatchers.IO) { runCatching { installBlocking(c, update = true) } }
    }

    fun cancel(c: RuntimeComponent) {
        cancelled += c
        calls[c]?.cancel()
    }

    /** 关掉失败提示。 */
    fun dismiss(c: RuntimeComponent) {
        if (tasks.value[c] is ComponentTask.Failed) clearTask(c)
    }

    /** 删除组件（含解压出来的数据）。本进程已加载的不能删，返回 false。 */
    suspend fun delete(c: RuntimeComponent): Boolean = withContext(Dispatchers.IO) {
        locks.getValue(c).withLock {
            if (c in loaded.value) return@withLock false
            File(root, c.key).forceDelete()
            if (c == RuntimeComponent.Python) app.deleteSharedPreferences("component_python_chaquopy")
            saveInstalled(c, null)
            true
        }
    }

    // ---- 内部 --------------------------------------------------------------------------------

    private fun download(c: RuntimeComponent, m: ComponentsManifest, file: ComponentFile, target: File) {
        var last: Exception? = null
        val certificateFailures = mutableListOf<String>()
        for (candidate in candidateUrls(baseUrl + file.name, m.mirrors)) {
            if (c in cancelled) throw ComponentException("已取消")
            try {
                downloadVerified(c, candidate, file, target, http)
                return
            } catch (e: Exception) {
                last = e
                if (e.isCertificateFailure()) certificateFailures += candidate
                target.delete()
            }
        }
        // 网络对 GitHub / 镜像做了证书拦截时，最后再用不校验证书的连接取一次文件；
        // SHA-256 仍然必须和清单一致，所以拿到错误内容照样装不上。
        if (certificateFailures.isNotEmpty()) {
            AppLog.w("Component", "${c.title} 证书校验失败，按 SHA-256 兜底重试：${last?.message}")
            for (candidate in certificateFailures) {
                if (c in cancelled) throw ComponentException("已取消")
                try {
                    downloadVerified(c, candidate, file, target, insecureHttp)
                    return
                } catch (e: Exception) {
                    last = e
                    target.delete()
                }
            }
        }
        throw ComponentException("下载失败：${last?.message ?: "没有可用地址"}", last)
    }

    /** 下载到 [target] 并按清单校验；镜像可能把错误页当文件返回，SHA-256 对上才算下载成功。 */
    private fun downloadVerified(c: RuntimeComponent, url: String, file: ComponentFile, target: File, client: OkHttpClient) {
        setTask(c, ComponentTask.Downloading(0, 0))
        downloadFrom(c, url, file, target, client)
        setTask(c, ComponentTask.Verifying)
        ComponentVerifier.checkSha256(target, file.sha256)
    }

    /** 同一地址的候选线路：清单自带的前缀 → GitHub 镜像（镜像优先、直连兜底）。 */
    private fun candidateUrls(target: String, prefixes: List<String>): List<String> {
        val urls = LinkedHashSet<String>()
        prefixes.filter { it.isNotBlank() }.forEach { urls += it + target }
        mirrorRoutes(target).forEach { route -> route.urlFor(target)?.let(urls::add) }
        urls += target
        return urls.toList()
    }

    private fun downloadFrom(c: RuntimeComponent, url: String, file: ComponentFile, target: File, client: OkHttpClient) {
        val call = client.newCall(Request.Builder().url(url).build())
        calls[c] = call
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val total = resp.body.contentLength().takeIf { it > 0 } ?: file.size
                var read = 0L
                var reported = 0L
                // 连上了但一直很慢的镜像 5 秒就踢掉，免得卡在一条线路上把整次安装拖死
                val gateBytes = minOf(GithubMirrors.SPEED_GATE_MIN_BYTES, if (total > 0) total else Long.MAX_VALUE)
                val gateDeadline = System.currentTimeMillis() + GithubMirrors.SPEED_GATE_MS
                resp.body.byteStream().use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            read += n
                            if (read - reported >= 256 * 1024) {
                                reported = read
                                setTask(c, ComponentTask.Downloading(read, total))
                            }
                            if (read < gateBytes && System.currentTimeMillis() > gateDeadline) {
                                throw IOException("前 ${GithubMirrors.SPEED_GATE_MS / 1000} 秒只下载了 ${read / 1024} KB，低于速度门槛")
                            }
                        }
                    }
                }
                if (file.size > 0 && read != file.size) throw IOException("下载不完整（$read / ${file.size}）")
            }
        } finally {
            calls.remove(c)
        }
    }

    private fun fetchText(url: String): String =
        http.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { resp ->
            if (resp.code == 404) throw IOException("还没有发布运行组件")
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body.string()
        }

    private fun setTask(c: RuntimeComponent, task: ComponentTask) = tasks.update { it + (c to task) }

    private fun clearTask(c: RuntimeComponent) = tasks.update { it - c }

    @Synchronized
    private fun saveInstalled(c: RuntimeComponent, record: InstalledComponent?) {
        val next = installed.value.toMutableMap().apply { if (record == null) remove(c.key) else put(c.key, record) }
        root.mkdirs()
        writeAtomic(installedFile, json.encodeToString(INSTALLED, next))
        installed.value = next
    }

    private fun readInstalled(): Map<String, InstalledComponent> =
        runCatching { json.decodeFromString(INSTALLED, installedFile.readText()) }.getOrDefault(emptyMap())

    private fun readCachedManifest(): ComponentsManifest? =
        runCatching { json.decodeFromString(ComponentsManifest.serializer(), manifestFile.readText()) }.getOrNull()

    /** 删掉旧 revision、半截的下载；`data/` 保留。 */
    private fun removeStale(c: RuntimeComponent) {
        val keep = installed.value[c.key]?.dir
        File(root, c.key).listFiles()?.forEach { f ->
            if (f.name != keep && f.name != "data") f.forceDelete()
        }
    }

    /** 启动时清理：旧 revision、不再兼容的版本、内置 Python 时代留下的解压目录。 */
    private fun housekeeping() {
        RuntimeComponent.entries.forEach { c ->
            locks.getValue(c).withLock {
                val record = installed.value[c.key]
                if (record != null && (record.compat != c.compat || record.abi != abi || current(c) == null)) {
                    // 兼容键变了（app 升级）或文件不全：记录作废，用到时重新下载
                    saveInstalled(c, null)
                }
                if (c !in loaded.value) removeStale(c)
            }
        }
        File(app.filesDir, "chaquopy").deleteRecursively()
        File(app.cacheDir, "chaquopy").deleteRecursively()
        app.deleteSharedPreferences("chaquopy")
    }

    /** 组件文件都是只读的（Android 14 起动态加载要求）；有的文件系统删只读文件会失败，先恢复可写。 */
    private fun File.forceDelete() {
        walkBottomUp().forEach { it.setWritable(true); it.delete() }
    }

    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private companion object {
        const val GITHUB_URL_PREFIX = "https://github.com/"
        val INSTALLED = MapSerializer(String.serializer(), InstalledComponent.serializer())
    }
}

/** 异常链是不是 TLS 证书问题（找不到信任根、主机名不符）：只有这种失败才值得用不校验证书的连接兜底。 */
internal fun Throwable.isCertificateFailure(): Boolean {
    var e: Throwable? = this
    val seen = HashSet<Throwable>()
    while (e != null && seen.add(e)) {
        if (e is CertPathValidatorException || e is CertificateException || e is SSLPeerUnverifiedException) return true
        e = e.cause
    }
    return false
}
