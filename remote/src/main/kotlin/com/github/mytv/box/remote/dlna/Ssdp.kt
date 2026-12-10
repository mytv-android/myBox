package com.github.mytv.box.remote.dlna

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/** 一条 SSDP 报文（M-SEARCH 应答或 NOTIFY）。头名一律转小写。 */
data class SsdpMessage(val startLine: String, val headers: Map<String, String>, val sender: InetAddress? = null) {
    val location: String? get() = headers["location"]
    val usn: String? get() = headers["usn"]
    /** 应答用 ST，NOTIFY 用 NT。 */
    val target: String? get() = headers["st"] ?: headers["nt"]
    val isSearch: Boolean get() = startLine.startsWith("M-SEARCH", ignoreCase = true)
    val isNotify: Boolean get() = startLine.startsWith("NOTIFY", ignoreCase = true)
    val isByeBye: Boolean get() = headers["nts"].equals("ssdp:byebye", ignoreCase = true)

    /** USN 的 `uuid:xxx` 部分，即设备 UDN。 */
    val udn: String? get() = usn?.substringBefore("::")?.takeIf { it.startsWith("uuid:", ignoreCase = true) }

    companion object {
        fun parse(text: String, sender: InetAddress? = null): SsdpMessage? {
            val lines = text.split("\r\n", "\n")
            val start = lines.firstOrNull()?.trim().orEmpty()
            if (start.isEmpty()) return null
            val headers = LinkedHashMap<String, String>()
            for (line in lines.drop(1)) {
                val idx = line.indexOf(':')
                if (idx <= 0) continue
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
            return SsdpMessage(start, headers, sender)
        }

        fun search(target: String, mx: Int = 3): String =
            "M-SEARCH * HTTP/1.1\r\n" +
                "HOST: ${Upnp.SSDP_HOST}:${Upnp.SSDP_PORT}\r\n" +
                "MAN: \"ssdp:discover\"\r\n" +
                "MX: $mx\r\n" +
                "ST: $target\r\n" +
                "USER-AGENT: ${Upnp.serverToken()}\r\n\r\n"
    }
}

/**
 * SSDP 发现（规范 §5.13.1）：向 239.255.255.250:1900 发 M-SEARCH，收单播应答。
 *
 * 搜 `ssdp:all` 的同时再搜一次 MediaRenderer:1——有些电视对 ssdp:all 不应答。UDP 会丢包，每个目标发三遍。
 * Android 上调用方要先拿 `WifiManager.MulticastLock`，否则收不到组播相关的应答。
 */
class SsdpSearcher(
    /** 绑定到局域网网卡的地址；null 让系统选（多网卡时可能走错网卡）。 */
    private val bindAddress: InetAddress? = null,
) {
    fun search(
        targets: List<String> = listOf("ssdp:all", Upnp.MEDIA_RENDERER),
        timeoutMs: Long = 10_000,
        mx: Int = 3,
    ): Flow<SsdpMessage> = flow {
        DatagramSocket(InetSocketAddress(bindAddress, 0)).use { socket ->
            socket.soTimeout = 250
            val group = InetAddress.getByName(Upnp.SSDP_HOST)
            val deadline = System.currentTimeMillis() + timeoutMs
            val sendTimes = longArrayOf(0, 400, 1500)
            var sent = 0
            val started = System.currentTimeMillis()
            val seen = HashSet<String>()
            val buf = ByteArray(8 * 1024)
            while (System.currentTimeMillis() < deadline && currentCoroutineContext().isActive) {
                if (sent < sendTimes.size && System.currentTimeMillis() - started >= sendTimes[sent]) {
                    for (t in targets) {
                        val bytes = SsdpMessage.search(t, mx).toByteArray(Charsets.US_ASCII)
                        runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, Upnp.SSDP_PORT)) }
                    }
                    sent++
                }
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val msg = SsdpMessage.parse(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address) ?: continue
                if (!msg.startLine.startsWith("HTTP/", ignoreCase = true)) continue
                val key = (msg.location ?: continue) + "|" + (msg.udn ?: msg.usn.orEmpty())
                if (seen.add(key)) emit(msg)
            }
        }
    }.flowOn(Dispatchers.IO)
}

/**
 * 渲染端的 SSDP 公告：加入组播组应答 M-SEARCH，定时发 ssdp:alive，停止时发 ssdp:byebye。
 * [location] 每次发送时现取（端口、局域网地址可能变）。
 */
class SsdpAdvertiser(
    private val udn: String,
    private val deviceType: String,
    private val services: List<String>,
    private val location: () -> String?,
    private val interfaceAddress: () -> InetAddress?,
    private val server: String = Upnp.serverToken(),
    private val maxAge: Int = 1800,
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
) {
    @Volatile private var socket: MulticastSocket? = null
    @Volatile private var running = false
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    /** 所有要公告的 (NT, USN)。 */
    internal fun notificationTypes(): List<Pair<String, String>> = buildList {
        add("upnp:rootdevice" to "$udn::upnp:rootdevice")
        add(udn to udn)
        add(deviceType to "$udn::$deviceType")
        services.forEach { add(it to "$udn::$it") }
    }

    /** 按 ST 选出要应答的 (ST, USN)；不匹配返回空。 */
    internal fun responsesFor(st: String): List<Pair<String, String>> {
        val all = notificationTypes()
        return when {
            st.equals("ssdp:all", ignoreCase = true) -> all
            else -> all.filter { it.first.equals(st, ignoreCase = true) }
        }
    }

    @Synchronized
    fun start() {
        if (running) return
        val group = InetAddress.getByName(Upnp.SSDP_HOST)
        val s = MulticastSocket(null).apply {
            reuseAddress = true
            bind(InetSocketAddress(Upnp.SSDP_PORT))
            timeToLive = 4
            soTimeout = 1000
        }
        val iface = interfaceAddress()?.let { runCatching { NetworkInterface.getByInetAddress(it) }.getOrNull() }
        try {
            if (iface != null) {
                s.joinGroup(InetSocketAddress(group, Upnp.SSDP_PORT), iface)
                runCatching { s.networkInterface = iface }
            } else {
                @Suppress("DEPRECATION")
                s.joinGroup(group)
            }
        } catch (e: Exception) {
            s.close()
            throw e
        }
        socket = s
        running = true
        thread = Thread({ loop(s, group) }, "ssdp-advertiser").apply { isDaemon = true; start() }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        val s = socket ?: return
        runCatching { sendNotify(s, InetAddress.getByName(Upnp.SSDP_HOST), alive = false) }
        runCatching { s.close() }
        socket = null
        thread = null
    }

    /** 立即补发一轮 alive（地址变化后调用）。 */
    fun announce() {
        val s = socket ?: return
        runCatching { sendNotify(s, InetAddress.getByName(Upnp.SSDP_HOST), alive = true) }
    }

    private fun loop(s: MulticastSocket, group: InetAddress) {
        val buf = ByteArray(8 * 1024)
        var nextNotify = 0L
        while (running) {
            val now = System.currentTimeMillis()
            if (now >= nextNotify) {
                runCatching { sendNotify(s, group, alive = true) }.onFailure { logger("SSDP NOTIFY 失败", it) }
                nextNotify = now + (maxAge / 3).coerceAtMost(60) * 1000L
            }
            val packet = DatagramPacket(buf, buf.size)
            try {
                s.receive(packet)
            } catch (_: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                if (running) logger("SSDP 接收失败", e)
                break
            }
            val msg = SsdpMessage.parse(String(packet.data, 0, packet.length, Charsets.UTF_8), packet.address) ?: continue
            if (!msg.isSearch) continue
            val st = msg.headers["st"] ?: continue
            val matches = responsesFor(st)
            if (matches.isEmpty()) continue
            val loc = location() ?: continue
            val mx = msg.headers["mx"]?.toIntOrNull()?.coerceIn(0, 3) ?: 1
            // 按 MX 随机延迟一点再应答，避免一堆设备同时回包；上限 500ms，搜索方不用久等
            val delay = if (mx == 0) 0L else Random.nextLong(0, 500)
            val target = packet.socketAddress
            Thread {
                runCatching {
                    if (delay > 0) Thread.sleep(delay)
                    DatagramSocket().use { out ->
                        for ((nt, usn) in matches) {
                            val bytes = response(if (st.equals("ssdp:all", true)) nt else st, usn, loc).toByteArray(Charsets.UTF_8)
                            out.send(DatagramPacket(bytes, bytes.size, target))
                        }
                    }
                }
            }.apply { isDaemon = true }.start()
        }
    }

    private fun sendNotify(s: MulticastSocket, group: InetAddress, alive: Boolean) {
        val loc = location() ?: return
        for ((nt, usn) in notificationTypes()) {
            val text = buildString {
                append("NOTIFY * HTTP/1.1\r\n")
                append("HOST: ${Upnp.SSDP_HOST}:${Upnp.SSDP_PORT}\r\n")
                if (alive) {
                    append("CACHE-CONTROL: max-age=$maxAge\r\n")
                    append("LOCATION: $loc\r\n")
                    append("SERVER: $server\r\n")
                }
                append("NT: $nt\r\n")
                append("NTS: ${if (alive) "ssdp:alive" else "ssdp:byebye"}\r\n")
                append("USN: $usn\r\n\r\n")
            }
            val bytes = text.toByteArray(Charsets.UTF_8)
            s.send(DatagramPacket(bytes, bytes.size, group, Upnp.SSDP_PORT))
        }
    }

    internal fun response(st: String, usn: String, location: String): String =
        "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=$maxAge\r\n" +
            "DATE: ${httpDate()}\r\n" +
            "EXT:\r\n" +
            "LOCATION: $location\r\n" +
            "SERVER: $server\r\n" +
            "ST: $st\r\n" +
            "USN: $usn\r\n\r\n"

    private fun httpDate(): String = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("GMT") }.format(Date())

    companion object {
        /** 本机局域网 IPv4（用来选组播网卡）。 */
        fun lanInterfaceAddress(host: String?): InetAddress? =
            host?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }?.takeIf { it is Inet4Address }
    }
}
