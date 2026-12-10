package com.github.mytv.box.vod.download

import android.content.Context
import android.os.StatFs
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.VodRepository
import com.github.mytv.box.tvbox.Episode
import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.vod.db.DownloadDao
import com.github.mytv.box.vod.db.DownloadState
import com.github.mytv.box.vod.db.DownloadTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 点播下载（设计稿 S08「缓存」、S14「下载」）。与播放器解耦：
 * 1. 选集地址先走站点 play + JSON 解析拿到媒体地址（只能网页嗅探的暂不支持）；
 * 2. HLS：主列表挑最高画质 → 并发下载分片 / 密钥 / 初始化分片（可续传）→ 列表改写成本地相对路径；
 *    普通文件：`Range` 断点续传；
 * 3. WorkManager 前台任务执行（[DownloadWorker]），通知栏显示进度；
 * 4. 本地服务 `/download/<任务>/<文件>` 提供 Range 读取（[DownloadRoute]），播放走 `UrlPlayerRoute`，投屏也能用。
 *
 * 存储位置：应用专属外部存储 `Android/data/<包名>/files/downloads/<任务 id>/`，卸载即清除，不需要存储权限。
 */
class DownloadRepository(
    private val context: Context,
    okHttp: OkHttpClient,
    private val vod: VodRepository,
    private val sources: SourceRepository,
    private val dao: DownloadDao,
    private val scope: CoroutineScope,
) {
    private val http = okHttp.newBuilder().cache(null).build()
    private val json = Json { ignoreUnknownKeys = true }
    private val running = ConcurrentHashMap<String, Job>()

    val tasks: Flow<List<DownloadTask>> = dao.observe()

    fun observe(id: String): Flow<DownloadTask?> = dao.observe(id)

    val root: File
        get() = (context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")).apply { mkdirs() }

    fun dir(id: String): File = File(root, id)

    /** 本地服务上的播放地址（完成的、下载中的都能播）。 */
    fun localUrl(task: DownloadTask): String = LocalEndpoint.baseUrl() + "/download/${task.id}/${task.fileName.ifEmpty { "index.m3u8" }}"

    fun freeSpace(): Long = runCatching { StatFs(root.path).availableBytes }.getOrDefault(-1L)

    init {
        // 进程被杀时正在下载的任务回到队列
        scope.launch {
            dao.requeueRunning()
            if (dao.pending().isNotEmpty()) schedule()
        }
    }

    /** 把选中的几集加入队列；已有的任务（同站同片同线路同集）不重复添加，失败或暂停的会重新排队。 */
    suspend fun enqueue(
        siteKey: String,
        siteName: String,
        vodId: String,
        vodName: String,
        vodPic: String?,
        flag: String,
        episodes: List<Pair<Int, Episode>>,
    ): Int {
        val now = System.currentTimeMillis()
        var added = 0
        for ((index, ep) in episodes) {
            val id = taskId(siteKey, vodId, flag, index)
            val old = dao.get(id)
            if (old == null) {
                dao.insert(
                    DownloadTask(
                        id = id, siteKey = siteKey, siteName = siteName, vodId = vodId, vodName = vodName, vodPic = vodPic,
                        flag = flag, episodeIndex = index, episodeName = ep.name, episodeUrl = ep.url, createdAt = now + index, updatedAt = now,
                    ),
                )
                added++
            } else if (old.state == DownloadState.FAILED || old.state == DownloadState.PAUSED) {
                dao.setState(id, DownloadState.QUEUED, null, now)
                added++
            }
        }
        schedule()
        return added
    }

    fun pause(id: String) {
        scope.launch {
            dao.setState(id, DownloadState.PAUSED, null, System.currentTimeMillis())
            running[id]?.cancel()
        }
    }

    fun resume(id: String) {
        scope.launch {
            dao.setState(id, DownloadState.QUEUED, null, System.currentTimeMillis())
            schedule()
        }
    }

    fun pauseAll() {
        scope.launch {
            dao.pending().forEach { dao.setState(it.id, DownloadState.PAUSED, null, System.currentTimeMillis()) }
            running.values.forEach { it.cancel() }
        }
    }

    /** 删除任务与文件。 */
    fun delete(id: String) {
        scope.launch {
            running[id]?.cancel()
            dao.delete(id)
            withContext(Dispatchers.IO) { dir(id).deleteRecursively() }
        }
    }

    private fun schedule() {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    // ------------------------------------------------------------------------------- 执行（Worker 调用）

    /** 取下一个排队的任务并标记为下载中；没有时返回 null。 */
    internal suspend fun claimNext(): DownloadTask? {
        val next = dao.nextQueued() ?: return null
        dao.setState(next.id, DownloadState.RUNNING, null, System.currentTimeMillis())
        return next.copy(state = DownloadState.RUNNING)
    }

    /** 下载一个任务直到完成、失败或被暂停；[onProgress] 用来刷新通知。 */
    internal suspend fun run(task: DownloadTask, onProgress: suspend (DownloadTask) -> Unit) = coroutineScope {
        val job = launch(Dispatchers.IO) {
            try {
                execute(task, onProgress)
                dao.setState(task.id, DownloadState.DONE, null, System.currentTimeMillis())
            } catch (e: CancellationException) {
                // 暂停或删除：状态已由 pause / delete 写好
                throw e
            } catch (e: Exception) {
                dao.setState(task.id, DownloadState.FAILED, e.message ?: e.javaClass.simpleName, System.currentTimeMillis())
            }
        }
        running[task.id] = job
        job.join()
        running.remove(task.id)
        // 被暂停时 job 被取消，这里要把状态从 RUNNING 改回来（如果没被删掉）
        val after = dao.get(task.id)
        if (after != null && after.state == DownloadState.RUNNING) dao.setState(task.id, DownloadState.PAUSED, null, System.currentTimeMillis())
    }

    private suspend fun execute(initial: DownloadTask, onProgress: suspend (DownloadTask) -> Unit) {
        var task = initial
        val dir = dir(task.id).apply { mkdirs() }
        if (task.mediaUrl.isEmpty()) {
            task = resolveMedia(task)
            dao.upsert(task)
        }
        val headers = runCatching { json.decodeFromString(MapSerializer(String.serializer(), String.serializer()), task.headersJson) }.getOrDefault(emptyMap())
        if (task.kind.isEmpty()) {
            val hls = probeHls(task.mediaUrl, headers)
            task = task.copy(kind = if (hls) KIND_HLS else KIND_FILE, fileName = if (hls) INDEX else fileNameFor(task.mediaUrl))
            dao.upsert(task)
        }
        if (task.kind == KIND_HLS) downloadHls(task, dir, headers, onProgress) else downloadFile(task, dir, headers, onProgress)
    }

    /** 站点 play → JSON 解析；只能网页嗅探的地址不支持下载。 */
    private suspend fun resolveMedia(task: DownloadTask): DownloadTask {
        // 冷启动时配置还在从缓存恢复：最多等 30 秒
        withTimeoutOrNull(30_000) { sources.state.first { it is ConfigState.Ready } }
            ?: throw IOException("配置还没有加载好")
        val target = vod.resolve(task.siteKey, task.flag, task.episodeUrl)
        if (target.needsParse || target.url.isBlank()) {
            throw IOException(target.message ?: "这一集要在网页里嗅探播放地址，暂时不能缓存")
        }
        val url = target.url
        return task.copy(
            mediaUrl = url,
            headersJson = json.encodeToString(MapSerializer(String.serializer(), String.serializer()), target.headers),
        )
    }

    private fun probeHls(url: String, headers: Map<String, String>): Boolean {
        val path = url.substringBefore('?').lowercase()
        if (path.endsWith(".m3u8")) return true
        if (path.endsWith(".mp4") || path.endsWith(".mkv") || path.endsWith(".flv")) return false
        return runCatching {
            http.newCall(request(url, headers, "bytes=0-1023")).execute().use { res ->
                val type = res.header("Content-Type").orEmpty().lowercase()
                if (type.contains("mpegurl")) return@use true
                val source = res.body.source()
                source.request(64)
                M3u8.isPlaylist(source.buffer.clone().readUtf8())
            }
        }.getOrDefault(false)
    }

    private suspend fun downloadHls(task: DownloadTask, dir: File, headers: Map<String, String>, onProgress: suspend (DownloadTask) -> Unit) {
        var playlistUrl = task.mediaUrl
        var text = fetchText(playlistUrl, headers)
        if (!M3u8.isPlaylist(text)) throw IOException("地址返回的不是 HLS 播放列表")
        if (M3u8.isMaster(text)) {
            val best = M3u8.best(M3u8.variants(text, playlistUrl)) ?: throw IOException("主播放列表里没有可用的清晰度")
            playlistUrl = best.url
            text = fetchText(playlistUrl, headers)
        }
        val rewritten = M3u8.rewrite(text, playlistUrl)
        if (rewritten.segments.isEmpty()) throw IOException("播放列表里没有分片")
        // 先写改写后的列表和地址表：下载中也能边下边播（缺的分片由本地服务转到源地址）
        File(dir, INDEX).writeText(rewritten.playlist)
        File(dir, SOURCES).writeText(json.encodeToString(MapSerializer(String.serializer(), String.serializer()), rewritten.resources.associate { it.localName to it.url }))

        val total = rewritten.resources.size
        val done = AtomicInteger(rewritten.resources.count { File(dir, it.localName).isFile })
        val bytes = AtomicLong(rewritten.resources.sumOf { File(dir, it.localName).takeIf(File::isFile)?.length() ?: 0L })
        val gate = Semaphore(PARALLEL)
        var lastReport = 0L
        suspend fun report(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastReport < 700) return
            lastReport = now
            val d = done.get()
            val estimate = if (d > 0) bytes.get() * total / d else -1
            dao.progress(task.id, bytes.get(), estimate, d, total, now)
            onProgress(task.copy(segmentsDone = d, segmentsTotal = total, downloadedBytes = bytes.get(), totalBytes = estimate))
        }
        report(force = true)
        coroutineScope {
            rewritten.resources.map { res ->
                async {
                    val target = File(dir, res.localName)
                    if (target.isFile) return@async
                    gate.withPermit {
                        currentCoroutineContext().ensureActive()
                        val size = fetchToFile(res.url, headers, target)
                        bytes.addAndGet(size)
                        done.incrementAndGet()
                        report()
                    }
                }
            }.awaitAll()
        }
        report(force = true)
    }

    private suspend fun downloadFile(task: DownloadTask, dir: File, headers: Map<String, String>, onProgress: suspend (DownloadTask) -> Unit) {
        val target = File(dir, task.fileName)
        if (target.isFile) return
        val part = File(dir, task.fileName + PART)
        var attempt = 0
        while (true) {
            try {
                resumeDownload(task, part, headers, onProgress)
                break
            } catch (e: IOException) {
                if (++attempt >= RETRIES) throw e
            }
        }
        if (!part.renameTo(target)) throw IOException("无法保存文件")
    }

    private suspend fun resumeDownload(task: DownloadTask, part: File, headers: Map<String, String>, onProgress: suspend (DownloadTask) -> Unit) {
        val have = if (part.isFile) part.length() else 0L
        http.newCall(request(task.mediaUrl, headers, if (have > 0) "bytes=$have-" else null)).execute().use { res ->
            if (res.code == 416 && have > 0) return // 已经下完
            if (!res.isSuccessful) throw IOException("服务器返回 HTTP ${res.code}")
            val append = have > 0 && res.code == 206
            val total = when {
                append -> contentRangeTotal(res) ?: (have + res.body.contentLength())
                else -> res.body.contentLength()
            }
            var written = if (append) have else 0L
            var last = 0L
            res.body.byteStream().use { input ->
                java.io.FileOutputStream(part, append).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        val now = System.currentTimeMillis()
                        if (now - last > 700) {
                            last = now
                            dao.progress(task.id, written, total, 0, 0, now)
                            onProgress(task.copy(downloadedBytes = written, totalBytes = total))
                        }
                    }
                }
            }
            dao.progress(task.id, written, if (total > 0) total else written, 0, 0, System.currentTimeMillis())
        }
    }

    private fun contentRangeTotal(res: Response): Long? = res.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()

    private suspend fun fetchText(url: String, headers: Map<String, String>): String = withContext(Dispatchers.IO) {
        http.newCall(request(url, headers, null)).execute().use { res ->
            if (!res.isSuccessful) throw IOException("播放列表返回 HTTP ${res.code}")
            res.body.string()
        }
    }

    /** 下载到 `.part` 再改名；失败重试 [RETRIES] 次。返回文件大小。 */
    private suspend fun fetchToFile(url: String, headers: Map<String, String>, target: File): Long {
        var lastError: IOException? = null
        repeat(RETRIES) {
            currentCoroutineContext().ensureActive()
            try {
                val part = File(target.parentFile, target.name + PART)
                http.newCall(request(url, headers, null)).execute().use { res ->
                    if (!res.isSuccessful) throw IOException("分片返回 HTTP ${res.code}")
                    res.body.byteStream().use { input -> part.outputStream().use { input.copyTo(it, 64 * 1024) } }
                }
                if (!part.renameTo(target)) throw IOException("无法保存分片")
                return target.length()
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw lastError ?: IOException("分片下载失败")
    }

    private fun request(url: String, headers: Map<String, String>, range: String?): Request {
        val b = Request.Builder().url(url)
        headers.forEach { (k, v) -> runCatching { b.header(k, v) } }
        if (headers.keys.none { it.equals("User-Agent", true) }) b.header("User-Agent", "okhttp/3.12.13")
        if (range != null) b.header("Range", range)
        return b.build()
    }

    companion object {
        const val WORK_NAME = "vod-downloads"
        const val KIND_HLS = "hls"
        const val KIND_FILE = "file"
        const val INDEX = "index.m3u8"
        const val SOURCES = "sources.json"
        const val PART = ".part"
        private const val PARALLEL = 4
        private const val RETRIES = 3

        fun taskId(siteKey: String, vodId: String, flag: String, index: Int): String =
            MessageDigest.getInstance("MD5").digest("$siteKey|$vodId|$flag|$index".toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

        private val VIDEO_EXT = setOf("mp4", "mkv", "flv", "avi", "mov", "webm", "ts", "m4v", "wmv", "rmvb", "mp3", "m4a")

        fun fileNameFor(url: String): String {
            val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "").lowercase()
            return "video." + (ext.takeIf { it in VIDEO_EXT } ?: "mp4")
        }
    }
}
