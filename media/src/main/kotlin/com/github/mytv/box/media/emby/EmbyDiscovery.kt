package com.github.mytv.box.media.emby

import com.github.mytv.box.media.internal.MediaJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import kotlin.coroutines.coroutineContext

/** 局域网里找到的服务器（还没探测版本）。 */
data class DiscoveredServer(
    val id: String?,
    val name: String?,
    /** 服务器自报的地址（`http://192.168.1.20:8096`）；没有时用回包来源 IP + 8096。 */
    val address: String,
    /** 回应了哪一句：`who is JellyfinServer?` → Jellyfin，`who is EmbyServer?` → Emby。 */
    val kind: ServerKind,
)

@Serializable
internal data class DiscoveryReply(
    val address: String? = null,
    val id: String? = null,
    val name: String? = null,
    val endpointAddress: String? = null,
)

/**
 * UDP 7359 广播发现（§10.2）。Jellyfin 只回应 `who is JellyfinServer?`，Emby 只回应 `who is EmbyServer?`，
 * 所以两句话从两个不同的套接字发出，按哪个套接字收到回包就知道是哪家。
 *
 * Android：调用前需持有 `WifiManager.MulticastLock`（app 侧），否则很多机型收不到广播回包。
 */
object EmbyDiscovery {
    const val PORT = 7359
    const val JELLYFIN_QUERY = "who is JellyfinServer?"
    const val EMBY_QUERY = "who is EmbyServer?"

    /** 广播目标：255.255.255.255 加上每个 IPv4 网卡的子网广播地址。 */
    fun broadcastTargets(port: Int = PORT): List<InetSocketAddress> {
        val addresses = linkedSetOf<InetAddress>(InetAddress.getByName("255.255.255.255"))
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .filterIsInstance<Inet4Address>()
                .forEach(addresses::add)
        }
        return addresses.map { InetSocketAddress(it, port) }
    }

    /**
     * 广播并收集 [timeoutMillis] 内的回包（按 id / 地址去重）。可取消。
     * [targets] 默认是 [broadcastTargets]；测试时可指向本机端口。
     */
    suspend fun discover(
        timeoutMillis: Long = 3000,
        targets: List<InetSocketAddress> = broadcastTargets(),
    ): List<DiscoveredServer> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, DiscoveredServer>()
        DatagramSocket().use { jellyfinSocket ->
            DatagramSocket().use { embySocket ->
                for (socket in listOf(jellyfinSocket, embySocket)) {
                    socket.broadcast = true
                    socket.soTimeout = 200
                }
                val jq = JELLYFIN_QUERY.toByteArray(Charsets.UTF_8)
                val eq = EMBY_QUERY.toByteArray(Charsets.UTF_8)
                for (target in targets) {
                    runCatching { jellyfinSocket.send(DatagramPacket(jq, jq.size, target)) }
                    runCatching { embySocket.send(DatagramPacket(eq, eq.size, target)) }
                }
                val deadline = System.currentTimeMillis() + timeoutMillis
                val buffer = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    coroutineContext.ensureActive()
                    for ((socket, kind) in listOf(jellyfinSocket to ServerKind.Jellyfin, embySocket to ServerKind.Emby)) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        try {
                            socket.receive(packet)
                        } catch (_: SocketTimeoutException) {
                            continue
                        }
                        val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                        val server = parseReply(text, packet.address, kind) ?: continue
                        found.putIfAbsent(server.id ?: server.address, server)
                    }
                }
            }
        }
        found.values.toList()
    }

    /** 解析回包：JSON `{Address, Id, Name, EndpointAddress}`；不是 JSON 时按来源 IP 兜底。 */
    fun parseReply(text: String, sender: InetAddress?, kind: ServerKind): DiscoveredServer? {
        val trimmed = text.trim()
        if (trimmed == JELLYFIN_QUERY || trimmed == EMBY_QUERY) return null // 自己的广播被回环收到
        val reply = runCatching { EmbyJson.decodeFromString(DiscoveryReply.serializer(), trimmed) }.getOrNull()
            ?: runCatching { MediaJson.decodeFromString(DiscoveryReply.serializer(), trimmed) }.getOrNull()
        val fallback = sender?.hostAddress?.let { "http://$it:8096" }
        val address = reply?.address?.takeIf(String::isNotBlank)?.trimEnd('/') ?: fallback ?: return null
        if (reply == null && !trimmed.contains("Server", ignoreCase = true)) return null
        return DiscoveredServer(reply?.id, reply?.name, address, kind)
    }
}
