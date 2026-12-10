package com.github.mytv.box.remote.dlna

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class UpnpService(
    val serviceType: String,
    val serviceId: String,
    val controlUrl: String,
    val eventSubUrl: String?,
    val scpdUrl: String?,
)

/** 一台 DLNA 渲染器。[udn] 是稳定 ID（§5.13.1），界面用它标识设备。 */
data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val deviceType: String,
    val location: String,
    val manufacturer: String? = null,
    val modelName: String? = null,
    val iconUrl: String? = null,
    val services: List<UpnpService> = emptyList(),
) {
    val host: String? get() = location.toHttpUrlOrNull()?.host
    val avTransport: UpnpService? get() = services.firstOrNull { it.serviceType.startsWith("urn:schemas-upnp-org:service:AVTransport:") }
    val renderingControl: UpnpService? get() = services.firstOrNull { it.serviceType.startsWith("urn:schemas-upnp-org:service:RenderingControl:") }
    val isRenderer: Boolean get() = deviceType.startsWith("urn:schemas-upnp-org:device:MediaRenderer:") && avTransport != null

    /** 对方是 myBox 的渲染端（设备描述里 manufacturer 写的是 myBox）。 */
    val isMyBox: Boolean get() = manufacturer.equals("myBox", ignoreCase = true) || modelName?.startsWith("myBox") == true
}

class DlnaException(val code: Int?, message: String) : IOException(message)

/** 设备描述 XML → [DlnaDevice]。嵌入设备里找第一个 MediaRenderer。 */
object DeviceDescription {
    fun parse(xml: String, location: String): DlnaDevice? {
        val doc = runCatching { Upnp.parseXml(xml) }.getOrNull() ?: return null
        val root = doc.documentElement
        val base = root.childText("URLBase")?.takeIf { it.isNotBlank() } ?: location
        val top = root.child("device") ?: return null
        val device = findRenderer(top) ?: top
        val services = device.child("serviceList")?.children("service").orEmpty().mapNotNull { s ->
            val type = s.childText("serviceType") ?: return@mapNotNull null
            val control = s.childText("controlURL") ?: return@mapNotNull null
            UpnpService(
                serviceType = type,
                serviceId = s.childText("serviceId").orEmpty(),
                controlUrl = resolve(base, control),
                eventSubUrl = s.childText("eventSubURL")?.takeIf { it.isNotBlank() }?.let { resolve(base, it) },
                scpdUrl = s.childText("SCPDURL")?.takeIf { it.isNotBlank() }?.let { resolve(base, it) },
            )
        }
        val icon = device.child("iconList")?.children("icon").orEmpty()
            .sortedByDescending { it.childText("width")?.toIntOrNull() ?: 0 }
            .firstNotNullOfOrNull { it.childText("url") }
            ?.let { resolve(base, it) }
        val udn = device.childText("UDN") ?: return null
        return DlnaDevice(
            udn = udn,
            friendlyName = device.childText("friendlyName")?.takeIf { it.isNotBlank() } ?: (location.toHttpUrlOrNull()?.host ?: udn),
            deviceType = device.childText("deviceType").orEmpty(),
            location = location,
            manufacturer = device.childText("manufacturer"),
            modelName = device.childText("modelName"),
            iconUrl = icon,
            services = services,
        )
    }

    private fun findRenderer(device: Element): Element? {
        if (device.childText("deviceType")?.startsWith("urn:schemas-upnp-org:device:MediaRenderer:") == true) return device
        for (child in device.child("deviceList")?.children("device").orEmpty()) {
            findRenderer(child)?.let { return it }
        }
        return null
    }

    /** 相对地址按描述文件地址（或 URLBase）解析；有的设备 controlURL 不带开头的 `/`。 */
    fun resolve(base: String, path: String): String {
        if (path.startsWith("http://", true) || path.startsWith("https://", true)) return path
        val b = base.toHttpUrlOrNull() ?: return path
        // 不带 / 的相对路径按 URL 规则相对描述文件目录解析（UPnP 规范的做法）
        return b.resolve(path.trim())?.toString() ?: path
    }
}

/** 播放位置（GetPositionInfo）。 */
data class DlnaPosition(val positionMs: Long?, val durationMs: Long?, val trackUri: String?)

/**
 * DLNA 控制端（规范 §5.13.2）：SOAP 调 AVTransport / RenderingControl。
 *
 * 投放顺序：SetAVTransportURI → Play → 有进度时 Seek(REL_TIME)；Seek 失败忽略（很多渲染器不支持）。
 */
class DlnaController(client: OkHttpClient) {
    private val http = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
    private val seekSupport = ConcurrentHashMap<String, Boolean>()

    /** 发现渲染器：SSDP 应答 → 拉设备描述 → 只留有 AVTransport 的 MediaRenderer。找到一台出一台。 */
    fun discover(searcher: SsdpSearcher, timeoutMs: Long = 10_000): Flow<DlnaDevice> = channelFlow {
        val fetched = ConcurrentHashMap.newKeySet<String>()
        val udns = ConcurrentHashMap.newKeySet<String>()
        val limit = Semaphore(8)
        searcher.search(timeoutMs = timeoutMs).collect { msg ->
            val location = msg.location ?: return@collect
            if (!fetched.add(location)) return@collect
            launch {
                limit.withPermit {
                    val device = runCatching { describe(location) }.getOrNull() ?: return@withPermit
                    if (device.isRenderer && udns.add(device.udn)) send(device)
                }
            }
        }
    }

    suspend fun describe(location: String): DlnaDevice? = withContext(Dispatchers.IO) {
        val text = http.newCall(Request.Builder().url(location).header("User-Agent", Upnp.serverToken()).build()).execute().use {
            if (!it.isSuccessful) return@withContext null
            it.body.string()
        }
        DeviceDescription.parse(text, location)
    }

    /** SOAP 调用，返回响应参数（本地名 → 文本）。UPnP 错误抛 [DlnaException]。 */
    suspend fun invoke(service: UpnpService, action: String, args: List<Pair<String, String>>): Map<String, String> =
        withContext(Dispatchers.IO) {
            val body = buildString {
                append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
                append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
                append("<u:").append(action).append(" xmlns:u=\"").append(service.serviceType).append("\">")
                for ((k, v) in args) append('<').append(k).append('>').append(Upnp.escape(v)).append("</").append(k).append('>')
                append("</u:").append(action).append("></s:Body></s:Envelope>")
            }
            val request = Request.Builder()
                .url(service.controlUrl)
                .header("SOAPACTION", "\"${service.serviceType}#$action\"")
                .header("User-Agent", Upnp.serverToken())
                .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
                .build()
            http.newCall(request).execute().use { resp ->
                val text = resp.body.string()
                val doc = runCatching { Upnp.parseXml(text) }.getOrNull()
                if (!resp.isSuccessful) {
                    val err = doc?.documentElement?.descendant("UPnPError")
                    val code = err?.childText("errorCode")?.toIntOrNull()
                    val desc = err?.childText("errorDescription")
                    throw DlnaException(code, "$action 失败：HTTP ${resp.code}${code?.let { " / $it" }.orEmpty()}${desc?.let { " $it" }.orEmpty()}")
                }
                val out = LinkedHashMap<String, String>()
                doc?.documentElement?.descendant("${action}Response")?.let { r ->
                    var n = r.firstChild
                    while (n != null) {
                        if (n is Element) out[n.localNameOrTag()] = n.textContent.orEmpty()
                        n = n.nextSibling
                    }
                }
                out
            }
        }

    private fun avt(device: DlnaDevice) = device.avTransport ?: throw DlnaException(null, "设备离线或不支持投屏")

    suspend fun setUri(device: DlnaDevice, url: String, metadata: String) {
        invoke(avt(device), "SetAVTransportURI", listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to metadata))
    }

    suspend fun play(device: DlnaDevice) { invoke(avt(device), "Play", listOf("InstanceID" to "0", "Speed" to "1")) }
    suspend fun pause(device: DlnaDevice) { invoke(avt(device), "Pause", listOf("InstanceID" to "0")) }
    suspend fun stop(device: DlnaDevice) { invoke(avt(device), "Stop", listOf("InstanceID" to "0")) }

    suspend fun seek(device: DlnaDevice, positionMs: Long) {
        invoke(avt(device), "Seek", listOf("InstanceID" to "0", "Unit" to "REL_TIME", "Target" to Upnp.formatTime(positionMs)))
    }

    suspend fun position(device: DlnaDevice): DlnaPosition {
        val r = invoke(avt(device), "GetPositionInfo", listOf("InstanceID" to "0"))
        return DlnaPosition(Upnp.parseTime(r["RelTime"]), Upnp.parseTime(r["TrackDuration"]), r["TrackURI"])
    }

    /** `PLAYING` / `PAUSED_PLAYBACK` / `STOPPED` / `TRANSITIONING` / `NO_MEDIA_PRESENT`。 */
    suspend fun transportState(device: DlnaDevice): String? =
        invoke(avt(device), "GetTransportInfo", listOf("InstanceID" to "0"))["CurrentTransportState"]

    suspend fun volume(device: DlnaDevice): Int? {
        val rc = device.renderingControl ?: return null
        return invoke(rc, "GetVolume", listOf("InstanceID" to "0", "Channel" to "Master"))["CurrentVolume"]?.toIntOrNull()
    }

    suspend fun setVolume(device: DlnaDevice, volume: Int) {
        val rc = device.renderingControl ?: throw DlnaException(null, "设备不支持调音量")
        invoke(rc, "SetVolume", listOf("InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to volume.coerceIn(0, 100).toString()))
    }

    /**
     * 能否跳进度：看 AVTransport 的 SCPD 里有没有 Seek，且 SeekMode 允许 REL_TIME / ABS_TIME。
     * 拿不到 SCPD 时按「支持」处理（Seek 是 AVTransport:1 的必选动作，失败也只是忽略）。
     */
    suspend fun supportsSeek(device: DlnaDevice): Boolean {
        seekSupport[device.udn]?.let { return it }
        val scpd = device.avTransport?.scpdUrl ?: return true
        val result = runCatching {
            withContext(Dispatchers.IO) {
                http.newCall(Request.Builder().url(scpd).build()).execute().use { it.body.string() }
            }
        }.map { parseSeekSupport(it) }.getOrNull() ?: return true
        seekSupport[device.udn] = result
        return result
    }

    /**
     * 投放（§5.13.2）。SetAVTransportURI 失败时先 Stop 再试一次（有些电视正在播放时拒绝换地址）；
     * Play 失败直接失败；Seek 失败忽略。返回是否跳到了 [positionMs]。
     */
    suspend fun cast(device: DlnaDevice, item: DidlItem, positionMs: Long = 0): Boolean {
        val metadata = runCatching { Didl.build(item) }.getOrDefault("")
        try {
            setUri(device, item.url, metadata)
        } catch (e: DlnaException) {
            runCatching { stop(device) }
            setUri(device, item.url, metadata)
        }
        play(device)
        if (positionMs <= 0) return false
        // 有的渲染器 Play 之后要等进入 PLAYING 才接受 Seek：最多等 5 秒
        for (i in 0 until 10) {
            val state = runCatching { transportState(device) }.getOrNull()
            if (state == "PLAYING" || state == "PAUSED_PLAYBACK") break
            delay(500)
        }
        return runCatching { seek(device, positionMs) }.isSuccess
    }

    companion object {
        internal fun parseSeekSupport(scpd: String): Boolean {
            val doc = Upnp.parseXml(scpd)
            val root = doc.documentElement
            val hasSeek = root.child("actionList")?.children("action").orEmpty().any { it.childText("name") == "Seek" }
            if (!hasSeek) return false
            val modes = root.child("serviceStateTable")?.children("stateVariable").orEmpty()
                .firstOrNull { it.childText("name") == "A_ARG_TYPE_SeekMode" }
                ?.child("allowedValueList")?.children("allowedValue").orEmpty().map { it.textContent.trim().uppercase() }
            return modes.isEmpty() || "REL_TIME" in modes || "ABS_TIME" in modes
        }
    }
}
