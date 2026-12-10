package com.github.mytv.box.torrent

import com.github.mytv.box.server.MimeTypes
import com.github.mytv.box.tvbox.LocalEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TcpEndpoint
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.PieceFinishedAlert
import org.libtorrent4j.swig.settings_pack
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** P2P 链接不能播的原因（界面按类型给提示）。 */
class P2pException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 解析出来的种子：文件列表与默认选择。 */
data class TorrentMeta(
    val infoHash: String,
    val name: String,
    val files: List<TorrentFile>,
    val pieceLength: Int,
    val totalSize: Long,
) {
    val defaultFile: TorrentFile? get() = TorrentSelection.defaultFile(files)

    /** 按 libtorrent 的文件序号取（[files] 不含对齐用的填充文件，序号不连续）。 */
    fun file(index: Int): TorrentFile? = files.firstOrNull { it.index == index }
}

/** 开始播放后交给播放器的地址：视频与同名字幕都经本地服务提供。 */
data class TorrentPlayable(
    val url: String,
    val file: TorrentFile,
    val subtitles: List<Pair<TorrentFile, String>>,
)

/** 下载进度（界面「已连接 N 个对等端，缓冲 x%」）。 */
data class TorrentProgress(
    val progress: Float,
    val downloadRate: Int,
    val peers: Int,
    val seeds: Int,
    val totalDone: Long,
    val finished: Boolean,
)

/** 引擎参数。测试里关掉 DHT / LSD，只走本机。 */
data class TorrentSettings(
    val enableDht: Boolean = true,
    val enableLsd: Boolean = true,
    val listenInterfaces: String? = null,
    /** 磁力链接没带 tracker 时补上的公共 tracker（只用来更快拿到种子信息）。 */
    val extraTrackers: List<String> = DEFAULT_TRACKERS,
    val connectionsLimit: Int = 200,
    /** 读取时往前预取多少字节（按分片换算），越大越不容易卡，越费流量。 */
    val readAheadBytes: Long = 24L * 1024 * 1024,
    /** 等一个分片最多多久，超时就让播放器报错（换源或重试）。 */
    val pieceTimeoutMs: Long = 120_000,
) {
    companion object {
        val DEFAULT_TRACKERS = listOf(
            "udp://tracker.opentrackr.org:1337/announce",
            "udp://open.stealth.si:80/announce",
            "udp://tracker.torrent.eu.org:451/announce",
            "udp://exodus.desync.com:6969/announce",
            "udp://open.demonii.com:1337/announce",
            "udp://tracker.openbittorrent.com:6969/announce",
            "https://tracker.tamersunion.org:443/announce",
        )
    }
}

/**
 * 磁力 / 种子播放引擎（设计稿 S11，规范 §5.10）。
 *
 * - [open]：磁力先从 DHT / tracker 拿种子信息，种子文件直接下载；迅雷链接先还原；
 * - [play]：只下选中的视频与同名字幕，开顺序下载，并给开头与结尾（MP4 的 moov 常在末尾）的分片设截止时间；
 * - 播放器经本地服务 `/torrent/<hash>/<文件序号>/<文件名>` 读数据，没下完的分片会提高优先级并等待（[openStream]）。
 *
 * [nativeLibrary]：libtorrent 原生库从哪来。Android 上它是「BT 引擎」运行组件（不随安装包分发，第一次用时下载，
 * 阻塞），返回 `libtorrent4j.so` 的路径；为 null 时按 libtorrent4j 默认方式加载（桌面单元测试用系统属性指定）。
 */
class TorrentEngine(
    private val workDir: File,
    private val client: OkHttpClient,
    private val settings: TorrentSettings = TorrentSettings(),
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
    private val nativeLibrary: (() -> File)? = null,
) {
    private var session: SessionManager? = null
    private val metas = ConcurrentHashMap<String, Pair<TorrentMeta, TorrentInfo>>()
    private val locks = ConcurrentHashMap<String, Object>()
    private val metaDir = File(workDir, "meta")
    private val dataDir = File(workDir, "data")

    private val pieceListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(AlertType.PIECE_FINISHED.swig())
        override fun alert(alert: Alert<*>) {
            val a = alert as? PieceFinishedAlert ?: return
            val hash = runCatching { a.handle().infoHash().toHex() }.getOrNull() ?: return
            lockFor(hash).let { lock -> synchronized(lock) { lock.notifyAll() } }
        }
    }

    private fun lockFor(hash: String): Object = locks.getOrPut(hash) { Object() }

    @Volatile
    private var nativeReady = false

    /**
     * 加载原生库（第一次用到 libtorrent 的类之前）。拿组件失败（没网、取消）时不碰 libtorrent 的类，下次还能重试；
     * 类初始化失败则一直不可用（16 KB 页面的设备上可能失败）。
     */
    @Synchronized
    private fun ensureNative() {
        if (nativeReady) return
        nativeLibrary?.let { provide ->
            val lib = try {
                provide()
            } catch (e: Exception) {
                throw P2pException(e.message ?: "BT 引擎组件不可用", e)
            }
            System.setProperty("libtorrent4j.jni.path", lib.absolutePath)
        }
        try {
            Class.forName("org.libtorrent4j.swig.libtorrent_jni")
        } catch (t: Throwable) {
            logger("libtorrent 原生库加载失败", t)
            throw P2pException("这台设备不支持磁力播放（原生库加载失败）", t)
        }
        nativeReady = true
    }

    @Synchronized
    private fun session(): SessionManager {
        session?.let { if (it.isRunning) return it }
        ensureNative()
        dataDir.mkdirs(); metaDir.mkdirs()
        val pack = SettingsPack().apply {
            setEnableDht(settings.enableDht)
            setEnableLsd(settings.enableLsd)
            connectionsLimit(settings.connectionsLimit)
            activeDownloads(4)
            setMaxMetadataSize(16 * 1024 * 1024)
            settings.listenInterfaces?.let { listenInterfaces(it) }
            setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
            setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), false)
            setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), false)
        }
        val sm = SessionManager(false)
        sm.addListener(pieceListener)
        sm.start(SessionParams(pack))
        session = sm
        return sm
    }

    /** 解析链接，拿到文件列表。磁力最多等 [timeoutSec] 秒。 */
    suspend fun open(link: String, timeoutSec: Int = 90): TorrentMeta = withContext(Dispatchers.IO) {
        ensureNative()
        val url = P2pLinks.unwrap(link)
        val bytes = when (P2pLinks.kind(url)) {
            P2pKind.MAGNET -> {
                P2pLinks.infoHash(url)?.let { hash -> metas[hash]?.let { return@withContext it.first } }
                cachedMeta(url) ?: run {
                    val sm = session()
                    sm.fetchMagnet(withTrackers(url), timeoutSec, metaDir)
                        ?: throw P2pException("拿不到种子信息：${timeoutSec} 秒内没有找到对等端")
                }
            }
            P2pKind.TORRENT -> readTorrent(url)
            P2pKind.ED2K -> throw P2pException("暂不支持 ed2k 链接：这类链接需要电驴网络，myBox 目前只支持磁力与种子")
            null -> throw P2pException("不是磁力或种子链接")
        }
        val info = runCatching { TorrentInfo(bytes) }.getOrElse { throw P2pException("种子文件无效", it) }
        val hash = info.infoHash().toHex()
        metaDir.mkdirs()
        File(metaDir, "$hash.torrent").writeBytes(bytes)
        val fs = info.files()
        // BEP 47 / v2 混合种子里的填充文件（`.pad/…`）只用来对齐分片，不给用户看
        val files = (0 until fs.numFiles()).filterNot { fs.padFileAt(it) }
            .map { i -> TorrentFile(i, fs.filePath(i), fs.fileSize(i), fs.fileOffset(i)) }
        val meta = TorrentMeta(hash, info.name(), files, info.pieceLength(), info.totalSize())
        metas[hash] = meta to info
        meta
    }

    private fun cachedMeta(magnet: String): ByteArray? {
        val hash = P2pLinks.infoHash(magnet) ?: return null
        return File(metaDir, "$hash.torrent").takeIf { it.isFile && it.length() > 0 }?.readBytes()
    }

    private fun withTrackers(magnet: String): String {
        if (magnet.contains("&tr=") || settings.extraTrackers.isEmpty()) return magnet
        return magnet + settings.extraTrackers.joinToString("") { "&tr=" + URLEncoder.encode(it, "UTF-8") }
    }

    private fun readTorrent(url: String): ByteArray {
        val lower = url.lowercase()
        return when {
            lower.startsWith("data:") -> Base64.getDecoder().decode(url.substringAfter("base64,"))
            lower.startsWith("http://") || lower.startsWith("https://") ->
                client.newCall(Request.Builder().url(url).build()).execute().use {
                    if (!it.isSuccessful) throw P2pException("种子下载失败：HTTP ${it.code}")
                    it.body.bytes()
                }
            lower.startsWith("file://") -> File(url.substring(7)).readBytes()
            else -> File(url).takeIf { it.isFile }?.readBytes() ?: throw P2pException("找不到种子文件")
        }
    }

    /**
     * 开始下载 [fileIndex]（默认最大的视频）与它的同名字幕，返回本地播放地址。
     * [peers] 仅测试用（直接连本机做种端）。
     */
    fun play(meta: TorrentMeta, fileIndex: Int = meta.defaultFile?.index ?: 0, peers: List<Pair<String, Int>> = emptyList()): TorrentPlayable {
        val (_, info) = metas[meta.infoHash] ?: throw P2pException("请先打开链接")
        val file = meta.file(fileIndex) ?: throw P2pException("种子里没有这个文件")
        val subs = TorrentSelection.subtitlesFor(file, meta.files)
        val sm = session()
        val priorities = Array(info.numFiles()) { Priority.IGNORE }
        priorities[file.index] = Priority.DEFAULT
        subs.forEach { priorities[it.index] = Priority.TOP_PRIORITY }
        val existing = sm.find(info.infoHash())
        if (existing != null && existing.isValid) {
            existing.prioritizeFiles(priorities)
        } else {
            sm.download(
                info, File(dataDir, meta.infoHash).apply { mkdirs() }, null, priorities,
                peers.map { TcpEndpoint(it.first, it.second) },
                TorrentFlags.SEQUENTIAL_DOWNLOAD,
            )
        }
        val handle = handle(meta.infoHash) ?: throw P2pException("添加种子失败")
        handle.setFlags(TorrentFlags.SEQUENTIAL_DOWNLOAD)
        // 开头一段与最后两个分片优先：播放器先读文件头，MP4 还要读末尾的 moov
        val first = PieceMath.pieces(file, meta.pieceLength, 0, settings.readAheadBytes / 3)
        first.forEachIndexed { i, p -> handle.setPieceDeadline(p, 500 + i * 100) }
        val last = PieceMath.pieceAt(file, meta.pieceLength, file.size - 1)
        (maxOf(first.last + 1, last - 1)..last).forEach { handle.setPieceDeadline(it, 1500) }
        return TorrentPlayable(url(meta.infoHash, file), file, subs.map { it to url(meta.infoHash, it) })
    }

    fun url(hash: String, file: TorrentFile): String =
        LocalEndpoint.baseUrl() + TorrentStreamRoute.PREFIX + "/" + hash + "/" + file.index + "/" +
            URLEncoder.encode(file.name, "UTF-8").replace("+", "%20")

    private fun handle(hash: String): TorrentHandle? {
        val info = metas[hash]?.second ?: return null
        return session?.find(info.infoHash())?.takeIf { it.isValid }
    }

    fun progress(hash: String): TorrentProgress? {
        val st = runCatching { handle(hash)?.status() }.getOrNull() ?: return null
        return TorrentProgress(st.progress(), st.downloadPayloadRate(), st.numPeers(), st.numSeeds(), st.totalDone(), st.isFinished)
    }

    /** 每秒一次的进度，给播放器的缓冲提示用。 */
    fun progressFlow(hash: String): Flow<TorrentProgress> = flow {
        while (true) {
            progress(hash)?.let { emit(it) }
            delay(1000)
        }
    }

    /** 已下载的分片比例（界面「已缓冲」）：从 [position] 往后连续可读的字节数。 */
    fun bufferedAhead(hash: String, fileIndex: Int, position: Long): Long {
        val meta = metas[hash]?.first ?: return 0
        val file = meta.file(fileIndex) ?: return 0
        val h = handle(hash) ?: return 0
        var p = PieceMath.pieceAt(file, meta.pieceLength, position)
        val lastPiece = PieceMath.pieceAt(file, meta.pieceLength, file.size - 1)
        var bytes = 0L
        while (p <= lastPiece && h.havePiece(p)) {
            bytes += meta.pieceLength
            p++
        }
        return bytes
    }

    /**
     * 停掉一个种子。退出播放时传 `deleteFiles = false`：数据留 [CACHE_KEEP_MS]（设计稿 S11「退出播放后 24 小时自动清理」），
     * 期间再播同一个种子不用重新下载。
     */
    fun stop(hash: String, deleteFiles: Boolean = true) {
        val info = metas.remove(hash)?.second ?: return
        session?.let { sm ->
            sm.find(info.infoHash())?.takeIf { it.isValid }?.let { th -> runCatching { sm.remove(th) } }
        }
        val dir = File(dataDir, hash)
        if (deleteFiles) dir.deleteRecursively() else dir.setLastModified(System.currentTimeMillis())
        locks.remove(hash)?.let { synchronized(it) { it.notifyAll() } }
    }

    @Synchronized
    fun shutdown() {
        metas.keys.toList().forEach { stop(it) }
        session?.let { runCatching { it.stop() } }
        session = null
    }

    /** 删掉停止超过 [olderThanMs] 的下载数据（应用启动与每次退出播放时调用）；正在播的不动。 */
    fun clearCache(olderThanMs: Long = CACHE_KEEP_MS) {
        val now = System.currentTimeMillis()
        dataDir.listFiles()?.forEach { dir ->
            if (!metas.containsKey(dir.name) && now - dir.lastModified() >= olderThanMs) dir.deleteRecursively()
        }
    }

    /** 缓存目录剩余空间（文件选择页「缓存目录剩余 46 GB」）。 */
    fun freeSpace(): Long = workDir.apply { mkdirs() }.usableSpace

    /** 缓存目录里已下载数据的总大小。 */
    fun cacheSize(): Long = dataDir.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    companion object {
        const val CACHE_KEEP_MS = 24L * 60 * 60 * 1000
    }

    // ------------------------------------------------------------------------------------ 边下边读

    internal fun fileInfo(hash: String, index: Int): Pair<TorrentMeta, TorrentFile>? {
        val meta = metas[hash]?.first ?: return null
        val file = meta.file(index) ?: return null
        return meta to file
    }

    internal fun mimeType(file: TorrentFile): String = MimeTypes.of(file.name)

    /** 打开文件 [index] 从 [start] 起 [length] 字节的流；读到没下完的分片会等它下完。 */
    fun openStream(hash: String, index: Int, start: Long, length: Long): InputStream {
        val (meta, file) = fileInfo(hash, index) ?: throw P2pException("种子已关闭")
        val handle = handle(hash) ?: throw P2pException("种子已关闭")
        if (handle.filePriority(index) == Priority.IGNORE) handle.filePriority(index, Priority.DEFAULT)
        val path = File(File(dataDir, hash), file.path)
        return PieceInputStream(meta, file, handle, path, start, if (length < 0) file.size - start else length)
    }

    private inner class PieceInputStream(
        private val meta: TorrentMeta,
        private val file: TorrentFile,
        private val handle: TorrentHandle,
        private val path: File,
        start: Long,
        length: Long,
    ) : InputStream() {
        private var position = start
        private val end = minOf(file.size, start + length)
        private var raf: RandomAccessFile? = null
        private var deadlinesFrom = -1

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= end) return -1
            val piece = PieceMath.pieceAt(file, meta.pieceLength, position)
            if (!handle.havePiece(piece)) waitFor(piece)
            // 只读到当前分片末尾：后面的分片未必下完
            val pieceEndInFile = (piece.toLong() + 1) * meta.pieceLength - file.offset
            val n = minOf(len.toLong(), end - position, pieceEndInFile - position).toInt()
            val f = raf ?: RandomAccessFile(path, "r").also { raf = it }
            f.seek(position)
            val read = f.read(b, off, n)
            if (read > 0) position += read
            return read
        }

        private fun waitFor(piece: Int) {
            prioritize(piece)
            val lock = lockFor(meta.infoHash)
            val deadline = System.currentTimeMillis() + settings.pieceTimeoutMs
            while (!handle.havePiece(piece)) {
                if (!handle.isValid) throw P2pException("种子已关闭")
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) throw P2pException("等待数据超时：没有可用的对等端")
                synchronized(lock) { lock.wait(minOf(left, 500)) }
            }
        }

        /** 当前分片立刻要，后面一段按距离递增截止时间（预读）。 */
        private fun prioritize(piece: Int) {
            if (piece == deadlinesFrom) return
            deadlinesFrom = piece
            val window = (settings.readAheadBytes / meta.pieceLength).toInt().coerceAtLeast(4)
            val lastPiece = PieceMath.pieceAt(file, meta.pieceLength, file.size - 1)
            for (i in 0..window) {
                val p = piece + i
                if (p > lastPiece) break
                if (!handle.havePiece(p)) handle.setPieceDeadline(p, if (i == 0) 0 else 300 + i * 150)
            }
        }

        override fun close() {
            raf?.close()
            raf = null
        }
    }
}
