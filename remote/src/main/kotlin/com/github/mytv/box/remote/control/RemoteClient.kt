package com.github.mytv.box.remote.control

import com.github.mytv.box.tvbox.LocalEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** 附近的一台 TVBox 类设备。[info] 只有对方是 myBox 时才有（原版没有 `/device`）。 */
data class RemoteDevice(val host: String, val port: Int, val info: DeviceInfo? = null) {
    val address: String get() = "$host:$port"
    val isMyBox: Boolean get() = info?.app.equals("myBox", ignoreCase = true)
    val displayName: String get() = info?.name?.takeIf { it.isNotBlank() } ?: host
}

/** 推送结果。原版只能确认「电视已收到」（[Delivered]），myBox 之间有回执（[Accepted] / [Rejected]）。 */
sealed interface PushResult {
    data object Delivered : PushResult
    data object Accepted : PushResult
    data class Rejected(val message: String?) : PushResult
    data class Failed(val message: String) : PushResult

    val ok: Boolean get() = this is Delivered || this is Accepted
}

/**
 * 手机端：向电视推送（规范 §5.13.5 / §8.2.1）。[selfName] / [selfId] 放在请求头里，电视端「最近收到」显示是谁发的。
 */
class RemoteClient(
    client: OkHttpClient,
    private val selfName: () -> String,
    private val selfId: () -> String,
) {
    private val http = client.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()

    private fun base(device: RemoteDevice) = "http://${device.host}:${device.port}"

    private suspend fun action(device: RemoteDevice, params: List<Pair<String, String>>, receipt: Boolean = device.isMyBox): PushResult =
        withContext(Dispatchers.IO) {
            val form = FormBody.Builder().apply {
                params.forEach { (k, v) -> add(k, v) }
                if (receipt) add("receipt", "1")
            }.build()
            val request = Request.Builder().url(base(device) + "/action").post(form)
                .header(RemoteSender.HEADER_NAME, URLEncoder.encode(selfName(), "UTF-8"))
                .header(RemoteSender.HEADER_ID, selfId())
                .build()
            try {
                http.newCall(request).execute().use { resp ->
                    val text = resp.body.string().trim()
                    when {
                        resp.code == 403 -> PushResult.Failed("对方关闭了远程管理")
                        !resp.isSuccessful -> PushResult.Failed("HTTP ${resp.code}")
                        text.equals("ok", ignoreCase = true) -> PushResult.Delivered
                        text.startsWith("{") -> runCatching { RemoteJson.decodeFromString(Receipt.serializer(), text) }
                            .map { if (it.handled) PushResult.Accepted else PushResult.Rejected(it.message) }
                            .getOrElse { PushResult.Delivered }
                        else -> PushResult.Delivered
                    }
                }
            } catch (e: Exception) {
                PushResult.Failed(e.message ?: "连接失败")
            }
        }

    suspend fun search(device: RemoteDevice, word: String) = action(device, listOf("do" to "search", "word" to word))
    suspend fun api(device: RemoteDevice, url: String) = action(device, listOf("do" to "api", "url" to url))
    suspend fun liveApi(device: RemoteDevice, url: String) = action(device, listOf("do" to "liveApi", "url" to url))
    suspend fun danmuApi(device: RemoteDevice, url: String) = action(device, listOf("do" to "danmuApi", "url" to url))

    /** 推链接；请求头按 `url|k=v&…` 拼在后面（§8.2.1）。 */
    suspend fun push(device: RemoteDevice, url: String, headers: Map<String, String> = emptyMap()) =
        action(device, listOf("do" to "push", "url" to PushUrl.format(url, headers)))

    /**
     * 推整部片：对方是 myBox 时发 `do=vod`；原版 TVBox 退回只推地址（S17「对方是原版 TVBox 时退回只推地址」）。
     */
    suspend fun vod(device: RemoteDevice, push: VodPush): PushResult {
        if (device.isMyBox) return action(device, listOf("do" to "vod", "data" to RemoteJson.encodeToString(VodPush.serializer(), push)))
        val url = push.url ?: return PushResult.Failed("对方不是 myBox，需要先解析出播放地址")
        return push(device, url, push.headers)
    }

    suspend fun key(device: RemoteDevice, key: RemoteKey) = action(device, listOf("do" to "key", "key" to key.name))

    suspend fun control(device: RemoteDevice, command: String, value: Long? = null) =
        action(device, buildList { add("do" to "control"); add("cmd" to command); value?.let { add("value" to it.toString()) } })

    suspend fun status(device: RemoteDevice): NowPlaying? = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().add("do", "status").build()
        runCatching {
            http.newCall(Request.Builder().url(base(device) + "/action").post(form).build()).execute().use { resp ->
                val text = resp.body.string().trim()
                if (!resp.isSuccessful || !text.startsWith("{") || text == "{}") null
                else RemoteJson.decodeFromString(NowPlaying.serializer(), text)
            }
        }.getOrNull()
    }

    /** 探活：`POST /action` 空表单，回 `ok`（不分大小写）就是一台 TVBox（§5.13.5）。 */
    suspend fun probe(host: String, port: Int = DEFAULT_PORT, client: OkHttpClient = http): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url("http://$host:$port/action").post(FormBody.Builder().build()).build()).execute().use {
                it.isSuccessful && it.body.string().trim().equals("ok", ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    /** myBox 的设备信息；对方没有 `/device`（原版）时返回 null。 */
    suspend fun device(host: String, port: Int = DEFAULT_PORT, client: OkHttpClient = http): DeviceInfo? = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url("http://$host:$port/device").build()).execute().use { resp ->
                val text = resp.body.string().trim()
                if (resp.isSuccessful && text.startsWith("{")) RemoteJson.decodeFromString(DeviceInfo.serializer(), text) else null
            }
        }.getOrNull()
    }

    /** 手动输入的地址：`192.168.1.8`、`192.168.1.8:9979`、`http://…`。 */
    suspend fun connect(input: String): RemoteDevice? {
        val text = input.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        if (text.isEmpty()) return null
        val host = text.substringBefore(':')
        val port = text.substringAfter(':', "").toIntOrNull() ?: DEFAULT_PORT
        if (!probe(host, port)) return null
        return RemoteDevice(host, port, device(host, port))
    }

    // ------------------------------------------------------------------------------------ 扫描

    sealed interface ScanEvent {
        data class Progress(val checked: Int, val total: Int, val found: Int) : ScanEvent
        data class Found(val device: RemoteDevice) : ScanEvent
    }

    /**
     * 扫描本机所在 C 段（S19「附近的电视」，§5.13.5）：跳过自己，先试 [preferred]（以前连过的），
     * 再并发探测其余地址；原版是 254 个一起发，myBox 限制同时 [parallelism]（32）个。找到一台出一台。
     *
     * 本地服务的端口不固定（被占用时换端口），所以 [preferred] 里带端口的地址先按它自己的端口探，
     * 找不到再退回 [port]；其余地址只探 [port]。
     */
    fun scan(
        localIp: String,
        port: Int = DEFAULT_PORT,
        preferred: List<String> = emptyList(),
        parallelism: Int = 32,
        timeoutMs: Long = 1500,
    ): Flow<ScanEvent> = channelFlow {
        val prefix = localIp.substringBeforeLast('.', "")
        if (prefix.isEmpty()) return@channelFlow
        val preferredPorts = preferred.mapNotNull { address ->
            val host = address.substringBefore(':')
            val remembered = address.substringAfter(':', "").toIntOrNull()
            remembered?.takeIf { host != localIp }?.let { host to it }
        }.toMap()
        val hosts = LinkedHashSet<String>()
        preferred.map { it.substringBefore(':') }.filter { it != localIp }.forEach { hosts += it }
        (1..254).map { "$prefix.$it" }.filter { it != localIp }.forEach { hosts += it }
        val total = hosts.size
        val checked = AtomicInteger()
        val found = AtomicInteger()
        val quick = http.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs * 2, TimeUnit.MILLISECONDS)
            .build()
        val limit = Semaphore(parallelism)
        send(ScanEvent.Progress(0, total, 0))
        coroutineScope {
            for (host in hosts) {
                launch {
                    val candidates = listOfNotNull(preferredPorts[host], port).distinct()
                    val device = candidates.firstNotNullOfOrNull { candidate ->
                        if (limit.withPermit { probe(host, candidate, quick) }) {
                            RemoteDevice(host, candidate, async { device(host, candidate, quick) }.await())
                        } else {
                            null
                        }
                    }
                    if (device != null) {
                        found.incrementAndGet()
                        send(ScanEvent.Found(device))
                    }
                    send(ScanEvent.Progress(checked.incrementAndGet(), total, found.get()))
                }
            }
        }
    }

    companion object {
        /** 默认端口跟着本机服务的当前默认值走，不在这里另写一个数字。 */
        const val DEFAULT_PORT = LocalEndpoint.DEFAULT_PORT
    }
}
