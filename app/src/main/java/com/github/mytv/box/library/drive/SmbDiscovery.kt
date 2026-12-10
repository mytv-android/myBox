package com.github.mytv.box.library.drive

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.smb.SmbConnector
import com.github.mytv.box.media.smb.SmbLocation
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** 局域网里找到的一台设备（S16「发现设备」）。 */
data class SmbDevice(
    val host: String,
    val name: String? = null,
    val kind: SmbDeviceKind = SmbDeviceKind.Unknown,
    /** 通过哪几路找到的：mDNS / WS-Discovery / NetBIOS。 */
    val via: Set<String> = emptySet(),
    /** 探测到只支持 SMB1。 */
    val smb1Only: Boolean = false,
    /** 协商到的版本（「SMB 3.1.1」），探测过才有。 */
    val dialect: String? = null,
)

enum class SmbDeviceKind(val label: String) { Nas("NAS"), Computer("电脑"), Router("路由器存储"), Unknown("设备") }

/**
 * 三路同时找：mDNS 的 `_smb._tcp`（系统 NsdManager）、WS-Discovery（Windows 电脑）、NetBIOS 名称查询（老设备、路由器）。
 * 找到的设备再各自试一次 SMB 协商，标出只支持 SMB1 的。整个过程 [timeoutMs] 后结束。
 */
class SmbDiscovery(private val context: Context) {

    fun discover(timeoutMs: Long = 8_000): Flow<List<SmbDevice>> = callbackFlow {
        val found = ConcurrentHashMap<String, SmbDevice>()
        val probed = ConcurrentHashMap.newKeySet<String>()
        val emitLock = Mutex()

        suspend fun publish() = emitLock.withLock { trySend(found.values.sortedWith(compareBy({ it.name == null }, { it.name }, { it.host }))) }

        suspend fun add(device: SmbDevice) {
            found.merge(device.host, device) { a, b ->
                a.copy(
                    name = a.name ?: b.name,
                    kind = if (a.kind == SmbDeviceKind.Unknown) b.kind else a.kind,
                    via = a.via + b.via,
                    smb1Only = a.smb1Only || b.smb1Only,
                    dialect = a.dialect ?: b.dialect,
                )
            }
            publish()
            if (probed.add(device.host)) launch(Dispatchers.IO) { probe(device.host)?.let { add(it) } }
        }

        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val multicast = runCatching { wifi?.createMulticastLock("mybox-smb-discovery")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        val nsd = context.getSystemService(NsdManager::class.java)
        val resolveLock = Mutex()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                launch {
                    // 同一时间只能解析一个服务，排队
                    val resolved = resolveLock.withLock { resolve(nsd, serviceInfo) } ?: return@launch
                    val host = hostOf(resolved) ?: return@launch
                    add(SmbDevice(host, serviceInfo.serviceName, SmbDeviceKind.Nas, setOf("mDNS")))
                }
            }
        }
        runCatching { nsd?.discoverServices("_smb._tcp", NsdManager.PROTOCOL_DNS_SD, listener) }

        launch(Dispatchers.IO) { wsDiscovery { add(it) } }
        launch(Dispatchers.IO) { netbiosBroadcast { add(it) } }
        launch {
            delay(timeoutMs)
            // 其它途径找到、但没有 NetBIOS 名字的设备，单播问一次名字
            found.values.filter { it.name == null }.forEach { d ->
                launch(Dispatchers.IO) { netbiosName(d.host)?.let { (name, _) -> add(d.copy(name = name)) } }
            }
            delay(1_500)
            close()
        }
        publish()
        awaitClose {
            runCatching { nsd?.stopServiceDiscovery(listener) }
            runCatching { multicast?.release() }
        }
    }.flowOn(Dispatchers.Default)

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager?, info: NsdServiceInfo): NsdServiceInfo? {
        nsd ?: return null
        val result = CompletableDeferred<NsdServiceInfo?>()
        runCatching {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) { result.complete(null) }
                override fun onServiceResolved(serviceInfo: NsdServiceInfo) { result.complete(serviceInfo) }
            })
        }.onFailure { result.complete(null) }
        return withTimeoutOrNull(3_000) { result.await() }
    }

    @Suppress("DEPRECATION")
    private fun hostOf(info: NsdServiceInfo): String? {
        val address = if (Build.VERSION.SDK_INT >= 34) info.hostAddresses.firstOrNull { it is Inet4Address } ?: info.hostAddresses.firstOrNull() else info.host
        return address?.hostAddress
    }

    /** 试一次协商：只支持 SMB1 的设备在这一步就能认出来。认证失败也说明是 SMB2+（只是要账号）。 */
    private suspend fun probe(host: String): SmbDevice? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(8_000) {
            val connector = SmbConnector(SmbLocation(host = host, guest = true), timeoutSeconds = 5)
            try {
                val info = connector.connect()
                SmbDevice(host, info.serverName, dialect = info.dialect)
            } catch (e: MediaException) {
                when {
                    e.kind == MediaErrorKind.Unsupported && e.message?.contains("SMB1") == true -> SmbDevice(host, smb1Only = true, kind = SmbDeviceKind.Router)
                    else -> null
                }
            } catch (e: Exception) {
                null
            } finally {
                runCatching { connector.close() }
            }
        }
    }

    // ------------------------------------------------------------------------------------ WS-Discovery

    private suspend fun wsDiscovery(onFound: suspend (SmbDevice) -> Unit) {
        val probe = """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="http://www.w3.org/2003/05/soap-envelope" xmlns:wsa="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:wsd="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:wsdp="http://schemas.xmlsoap.org/ws/2006/02/devprof"><soap:Header><wsa:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</wsa:To><wsa:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</wsa:Action><wsa:MessageID>urn:uuid:${UUID.randomUUID()}</wsa:MessageID></soap:Header><soap:Body><wsd:Probe><wsd:Types>wsdp:Device</wsd:Types></wsd:Probe></soap:Body></soap:Envelope>"""
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 500
                val bytes = probe.toByteArray(Charsets.UTF_8)
                val target = InetSocketAddress(InetAddress.getByName("239.255.255.250"), 3702)
                repeat(2) { socket.send(DatagramPacket(bytes, bytes.size, target)) }
                receiveUntil(socket, 4_000) { packet ->
                    val text = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    if (!text.contains("ProbeMatch")) return@receiveUntil
                    val kind = if (text.contains("Computer", ignoreCase = true)) SmbDeviceKind.Computer else SmbDeviceKind.Unknown
                    onFound(SmbDevice(packet.address.hostAddress ?: return@receiveUntil, null, kind, setOf("WS-Discovery")))
                }
            }
        }
    }

    // ------------------------------------------------------------------------------------ NetBIOS

    private suspend fun netbiosBroadcast(onFound: suspend (SmbDevice) -> Unit) {
        runCatching {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                socket.soTimeout = 500
                val query = NetBios.nodeStatusQuery(0x2A2A)
                for (address in broadcastAddresses()) {
                    runCatching { socket.send(DatagramPacket(query, query.size, InetSocketAddress(address, 137))) }
                }
                receiveUntil(socket, 4_000) { packet ->
                    val parsed = NetBios.parseNodeStatus(packet.data.copyOfRange(packet.offset, packet.offset + packet.length)) ?: return@receiveUntil
                    if (!parsed.fileServer) return@receiveUntil
                    onFound(SmbDevice(packet.address.hostAddress ?: return@receiveUntil, parsed.name, SmbDeviceKind.Unknown, setOf("NetBIOS")))
                }
            }
        }
    }

    private fun netbiosName(host: String): Pair<String, Boolean>? = runCatching {
        DatagramSocket().use { socket ->
            socket.soTimeout = 1_200
            val query = NetBios.nodeStatusQuery(0x1B1B, broadcast = false)
            socket.send(DatagramPacket(query, query.size, InetSocketAddress(host, 137)))
            val buf = ByteArray(1024)
            val packet = DatagramPacket(buf, buf.size)
            socket.receive(packet)
            NetBios.parseNodeStatus(buf.copyOf(packet.length))?.let { it.name to it.fileServer }
        }
    }.getOrNull()

    private suspend fun receiveUntil(socket: DatagramSocket, durationMs: Long, onPacket: suspend (DatagramPacket) -> Unit) = coroutineScope {
        val deadline = System.currentTimeMillis() + durationMs
        val buf = ByteArray(8192)
        while (System.currentTimeMillis() < deadline) {
            val packet = DatagramPacket(buf, buf.size)
            try {
                socket.receive(packet)
            } catch (e: SocketTimeoutException) {
                continue
            }
            onPacket(packet)
        }
    }

    private fun broadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { it.broadcast }
                .forEach(result::add)
        }
        result += InetAddress.getByName("255.255.255.255")
        return result.toList()
    }
}

/** NetBIOS 节点状态查询（RFC 1002 4.2.17）：问「*」，回答里列出这台机器注册的名字。 */
object NetBios {
    data class NodeStatus(val name: String, val fileServer: Boolean, val workgroup: String?)

    fun nodeStatusQuery(transactionId: Int, broadcast: Boolean = true): ByteArray {
        val out = ByteArray(50)
        out[0] = (transactionId shr 8).toByte()
        out[1] = transactionId.toByte()
        out[3] = if (broadcast) 0x10 else 0x00
        out[5] = 1 // QDCOUNT
        out[12] = 0x20
        // 「*」后面补 15 个 0x00，按半字节编码成 32 个字母
        val raw = ByteArray(16).also { it[0] = '*'.code.toByte() }
        for (i in 0 until 16) {
            val b = raw[i].toInt() and 0xFF
            out[13 + i * 2] = ('A'.code + (b shr 4)).toByte()
            out[14 + i * 2] = ('A'.code + (b and 0x0F)).toByte()
        }
        out[45] = 0
        out[46] = 0x00
        out[47] = 0x21 // NBSTAT
        out[48] = 0x00
        out[49] = 0x01 // IN
        return out
    }

    fun parseNodeStatus(packet: ByteArray): NodeStatus? {
        if (packet.size < 57) return null
        // 头 12 字节 + 名字 34 字节 + 类型 2 + 类 2 + TTL 4 + 长度 2
        var pos = 12
        val nameLen = packet[pos].toInt() and 0xFF
        pos += 1 + nameLen + 1
        pos += 2 + 2 + 4 + 2
        if (pos >= packet.size) return null
        val count = packet[pos].toInt() and 0xFF
        pos += 1
        var name: String? = null
        var workgroup: String? = null
        var server = false
        repeat(count) {
            if (pos + 18 > packet.size) return@repeat
            val text = String(packet, pos, 15, Charsets.ISO_8859_1).trim()
            val suffix = packet[pos + 15].toInt() and 0xFF
            val group = (packet[pos + 16].toInt() and 0x80) != 0
            if (!group && suffix == 0x00 && name == null) name = text
            if (group && suffix == 0x00 && workgroup == null) workgroup = text
            if (!group && suffix == 0x20) server = true
            pos += 18
        }
        return NodeStatus(name ?: return null, server, workgroup)
    }
}
