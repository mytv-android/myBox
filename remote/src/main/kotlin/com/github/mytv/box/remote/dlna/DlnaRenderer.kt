package com.github.mytv.box.remote.dlna

import com.github.mytv.box.tvbox.LocalEndpoint
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 渲染端的播放状态（AVTransport 的 TransportState）。 */
enum class TransportState { NO_MEDIA_PRESENT, STOPPED, PLAYING, PAUSED_PLAYBACK, TRANSITIONING }

/** 渲染端收到的控制命令，由 app 的播放器执行（回调在服务端线程上，app 自己切主线程）。 */
interface RendererCallback {
    /** 控制端发来新地址（SetAVTransportURI）；[item] 带标题与 dc:description 里的请求头。 */
    fun onSetUri(item: DidlItem, controller: String?)
    fun onPlay()
    fun onPause()
    fun onStop()
    fun onSeek(positionMs: Long)
    fun onSetVolume(volume: Int)
    fun onSetMute(mute: Boolean)
}

/**
 * myBox 作为 DLNA 渲染器（设计稿 S17「作为 DLNA 渲染器」开关）。
 *
 * - 设备描述、三份 SCPD、SOAP 控制、GENA 事件都挂在本地服务的 `/dlna` 下；
 * - SSDP 公告由 [SsdpAdvertiser] 负责，[start] / [stop] 一起开关；
 * - 播放器状态由 app 通过 [update] / [updateVolume] 回写，GetPositionInfo 等查询直接读这里，状态变化时推 LastChange。
 */
class DlnaRenderer(
    private val client: OkHttpClient,
    /** 稳定的设备 UDN（`uuid:...`），app 首次生成后持久化。 */
    val udn: String,
    @Volatile var friendlyName: String,
    private val modelNumber: String = "1.0",
    private val logger: (String, Throwable?) -> Unit = { _, _ -> },
) : LocalRoute {
    override val prefix: String = PREFIX

    @Volatile var callback: RendererCallback? = null

    // ---- 状态（app 回写） ----
    @Volatile private var state = TransportState.NO_MEDIA_PRESENT
    @Volatile private var currentUri: String = ""
    @Volatile private var currentMetadata: String = ""
    @Volatile private var positionMs: Long = 0
    @Volatile private var durationMs: Long = 0
    @Volatile private var volume: Int = 50
    @Volatile private var mute: Boolean = false

    private val subscriptions = ConcurrentHashMap<String, Subscription>()
    private val notifier = Executors.newSingleThreadExecutor { r -> Thread(r, "dlna-gena").apply { isDaemon = true } }
    private val http = client.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()

    private var advertiser: SsdpAdvertiser? = null

    val isRunning: Boolean get() = advertiser?.isRunning == true

    fun location(): String? = LocalEndpoint.lanHost?.let { "http://$it:${LocalEndpoint.port}$PREFIX/device.xml" }

    /** 开始公告（app 需要先把本路由注册到本地服务，并持有 MulticastLock）。 */
    @Synchronized
    fun start() {
        if (advertiser?.isRunning == true) return
        advertiser = SsdpAdvertiser(
            udn = udn,
            deviceType = Upnp.MEDIA_RENDERER,
            services = listOf(Upnp.AV_TRANSPORT, Upnp.RENDERING_CONTROL, Upnp.CONNECTION_MANAGER),
            location = ::location,
            interfaceAddress = { SsdpAdvertiser.lanInterfaceAddress(LocalEndpoint.lanHost) },
            server = Upnp.serverToken(product = "myBox/$modelNumber"),
            logger = logger,
        ).also { it.start() }
    }

    @Synchronized
    fun stop() {
        advertiser?.stop()
        advertiser = null
        subscriptions.clear()
    }

    /** 网络变了（换 Wi-Fi）：重新加入组播并公告新地址。 */
    @Synchronized
    fun restart() {
        if (advertiser == null) return
        stop()
        start()
    }

    /** 播放器回写进度与状态；状态或地址变化时推事件。 */
    fun update(state: TransportState, positionMs: Long, durationMs: Long) {
        val changed = state != this.state
        this.state = state
        this.positionMs = positionMs.coerceAtLeast(0)
        this.durationMs = durationMs.coerceAtLeast(0)
        if (changed) notifyAll(AVT)
    }

    fun updateVolume(volume: Int, mute: Boolean) {
        val changed = volume != this.volume || mute != this.mute
        this.volume = volume.coerceIn(0, 100)
        this.mute = mute
        if (changed) notifyAll(RCS)
    }

    /** 本机自己切走了（播放别的内容）：清掉 DLNA 媒体，控制端会看到 STOPPED。 */
    fun clearMedia() {
        currentUri = ""
        currentMetadata = ""
        update(TransportState.NO_MEDIA_PRESENT, 0, 0)
    }

    // ------------------------------------------------------------------------------------ 路由

    override fun handle(request: LocalRequest): LocalResponse? {
        val path = request.path.removePrefix(PREFIX)
        return when {
            request.method == "SUBSCRIBE" -> subscribe(request, path)
            request.method == "UNSUBSCRIBE" -> unsubscribe(request)
            path == "/device.xml" -> xml(deviceXml())
            path == "/AVTransport.xml" -> xml(Scpd.AV_TRANSPORT)
            path == "/RenderingControl.xml" -> xml(Scpd.RENDERING_CONTROL)
            path == "/ConnectionManager.xml" -> xml(Scpd.CONNECTION_MANAGER)
            path.startsWith("/control/") && request.method == "POST" -> control(request, path.removePrefix("/control/"))
            else -> null
        }
    }

    private fun xml(text: String, status: Int = 200) = LocalResponse.text(status, text, "text/xml; charset=\"utf-8\"")
        .let { LocalResponse(it.status, it.mimeType, it.body, it.length, mapOf("Server" to Upnp.serverToken(product = "myBox/$modelNumber"))) }

    internal fun deviceXml(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<root xmlns=\"urn:schemas-upnp-org:device-1-0\" xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">")
        append("<specVersion><major>1</major><minor>0</minor></specVersion><device>")
        append("<deviceType>").append(Upnp.MEDIA_RENDERER).append("</deviceType>")
        append("<friendlyName>").append(Upnp.escape(friendlyName)).append("</friendlyName>")
        append("<manufacturer>myBox</manufacturer>")
        append("<manufacturerURL>https://github.com/mytv-android/myBox</manufacturerURL>")
        append("<modelDescription>myBox DLNA Media Renderer</modelDescription>")
        append("<modelName>myBox</modelName>")
        append("<modelNumber>").append(Upnp.escape(modelNumber)).append("</modelNumber>")
        append("<UDN>").append(Upnp.escape(udn)).append("</UDN>")
        append("<dlna:X_DLNADOC>DMR-1.50</dlna:X_DLNADOC>")
        append("<serviceList>")
        for ((type, name) in listOf(Upnp.AV_TRANSPORT to AVT, Upnp.RENDERING_CONTROL to RCS, Upnp.CONNECTION_MANAGER to CMS)) {
            append("<service><serviceType>").append(type).append("</serviceType>")
            append("<serviceId>urn:upnp-org:serviceId:").append(name).append("</serviceId>")
            append("<SCPDURL>").append(PREFIX).append('/').append(name).append(".xml</SCPDURL>")
            append("<controlURL>").append(PREFIX).append("/control/").append(name).append("</controlURL>")
            append("<eventSubURL>").append(PREFIX).append("/event/").append(name).append("</eventSubURL></service>")
        }
        append("</serviceList></device></root>")
    }

    // ------------------------------------------------------------------------------------ SOAP

    private class SoapFault(val code: Int, val description: String) : Exception(description)

    private fun control(request: LocalRequest, service: String): LocalResponse {
        val bytes = request.body ?: request.bodyFile?.readBytes() ?: return fault(402, "Invalid Args")
        val doc = runCatching { Upnp.parseXml(bytes) }.getOrNull() ?: return fault(402, "Invalid Args")
        val body = doc.documentElement.descendant("Body") ?: return fault(401, "Invalid Action")
        val actionEl = generateSequence(body.firstChild) { it.nextSibling }.filterIsInstance<Element>().firstOrNull()
            ?: return fault(401, "Invalid Action")
        val action = actionEl.localNameOrTag()
        val args = HashMap<String, String>()
        generateSequence(actionEl.firstChild) { it.nextSibling }.filterIsInstance<Element>()
            .forEach { args[it.localNameOrTag()] = it.textContent.orEmpty() }
        val serviceType = when (service) {
            AVT -> Upnp.AV_TRANSPORT
            RCS -> Upnp.RENDERING_CONTROL
            CMS -> Upnp.CONNECTION_MANAGER
            else -> return fault(401, "Invalid Action")
        }
        return try {
            val out = when (service) {
                AVT -> avTransport(action, args, request.remoteAddress)
                RCS -> renderingControl(action, args)
                else -> connectionManager(action)
            }
            xml(soapResponse(serviceType, action, out))
        } catch (f: SoapFault) {
            fault(f.code, f.description)
        } catch (e: Exception) {
            logger("DLNA $action 处理失败", e)
            fault(501, "Action Failed")
        }
    }

    private fun avTransport(action: String, args: Map<String, String>, from: String?): List<Pair<String, String>> {
        val cb = callback
        return when (action) {
            "SetAVTransportURI" -> {
                val uri = args["CurrentURI"]?.trim().orEmpty()
                if (uri.isEmpty()) throw SoapFault(714, "Illegal MIME-type")
                val meta = args["CurrentURIMetaData"].orEmpty()
                currentUri = uri
                currentMetadata = meta
                positionMs = 0
                durationMs = 0
                state = TransportState.TRANSITIONING
                val item = Didl.parse(meta, uri)?.copy(url = uri) ?: DidlItem(title = uri, url = uri)
                cb?.onSetUri(item, from)
                notifyAll(AVT)
                emptyList()
            }
            "SetNextAVTransportURI" -> emptyList()
            "Play" -> { cb?.onPlay(); emptyList() }
            "Pause" -> { cb?.onPause(); emptyList() }
            "Stop" -> { cb?.onStop(); emptyList() }
            "Seek" -> {
                val unit = args["Unit"].orEmpty().uppercase()
                if (unit != "REL_TIME" && unit != "ABS_TIME" && unit != "ABS_COUNT" && unit != "REL_COUNT") throw SoapFault(710, "Seek mode not supported")
                val target = Upnp.parseTime(args["Target"]) ?: throw SoapFault(711, "Illegal seek target")
                positionMs = target
                cb?.onSeek(target)
                emptyList()
            }
            "Next", "Previous" -> emptyList()
            "SetPlayMode" -> emptyList()
            "GetMediaInfo" -> listOf(
                "NrTracks" to if (currentUri.isEmpty()) "0" else "1",
                "MediaDuration" to Upnp.formatTime(durationMs),
                "CurrentURI" to currentUri,
                "CurrentURIMetaData" to currentMetadata,
                "NextURI" to "", "NextURIMetaData" to "",
                "PlayMedium" to "NETWORK", "RecordMedium" to "NOT_IMPLEMENTED", "WriteStatus" to "NOT_IMPLEMENTED",
            )
            "GetTransportInfo" -> listOf(
                "CurrentTransportState" to state.name,
                "CurrentTransportStatus" to "OK",
                "CurrentSpeed" to "1",
            )
            "GetPositionInfo" -> listOf(
                "Track" to if (currentUri.isEmpty()) "0" else "1",
                "TrackDuration" to Upnp.formatTime(durationMs),
                "TrackMetaData" to currentMetadata,
                "TrackURI" to currentUri,
                "RelTime" to Upnp.formatTime(positionMs),
                "AbsTime" to Upnp.formatTime(positionMs),
                "RelCount" to "2147483647", "AbsCount" to "2147483647",
            )
            "GetDeviceCapabilities" -> listOf("PlayMedia" to "NETWORK", "RecMedia" to "NOT_IMPLEMENTED", "RecQualityModes" to "NOT_IMPLEMENTED")
            "GetTransportSettings" -> listOf("PlayMode" to "NORMAL", "RecQualityMode" to "NOT_IMPLEMENTED")
            "GetCurrentTransportActions" -> listOf("Actions" to currentActions())
            else -> throw SoapFault(401, "Invalid Action")
        }
    }

    private fun currentActions(): String = when (state) {
        TransportState.PLAYING -> "Pause,Stop,Seek"
        TransportState.PAUSED_PLAYBACK -> "Play,Stop,Seek"
        TransportState.STOPPED -> if (currentUri.isEmpty()) "" else "Play,Seek"
        TransportState.TRANSITIONING -> "Stop"
        TransportState.NO_MEDIA_PRESENT -> ""
    }

    private fun renderingControl(action: String, args: Map<String, String>): List<Pair<String, String>> = when (action) {
        "GetVolume" -> listOf("CurrentVolume" to volume.toString())
        "SetVolume" -> {
            val v = args["DesiredVolume"]?.trim()?.toIntOrNull() ?: throw SoapFault(402, "Invalid Args")
            volume = v.coerceIn(0, 100)
            callback?.onSetVolume(volume)
            notifyAll(RCS)
            emptyList()
        }
        "GetMute" -> listOf("CurrentMute" to if (mute) "1" else "0")
        "SetMute" -> {
            val m = args["DesiredMute"]?.trim()
            mute = m == "1" || m.equals("true", ignoreCase = true)
            callback?.onSetMute(mute)
            notifyAll(RCS)
            emptyList()
        }
        "ListPresets" -> listOf("CurrentPresetNameList" to "FactoryDefaults")
        "SelectPreset" -> emptyList()
        else -> throw SoapFault(401, "Invalid Action")
    }

    private fun connectionManager(action: String): List<Pair<String, String>> = when (action) {
        "GetProtocolInfo" -> listOf("Source" to "", "Sink" to SINK_PROTOCOLS)
        "GetCurrentConnectionIDs" -> listOf("ConnectionIDs" to "0")
        "GetCurrentConnectionInfo" -> listOf(
            "RcsID" to "0", "AVTransportID" to "0", "ProtocolInfo" to "", "PeerConnectionManager" to "",
            "PeerConnectionID" to "-1", "Direction" to "Input", "Status" to "OK",
        )
        else -> throw SoapFault(401, "Invalid Action")
    }

    private fun soapResponse(serviceType: String, action: String, out: List<Pair<String, String>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
        append("<u:").append(action).append("Response xmlns:u=\"").append(serviceType).append("\">")
        for ((k, v) in out) append('<').append(k).append('>').append(Upnp.escape(v)).append("</").append(k).append('>')
        append("</u:").append(action).append("Response></s:Body></s:Envelope>")
    }

    private fun fault(code: Int, description: String): LocalResponse = xml(
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>" +
            "<s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>" +
            "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>$code</errorCode>" +
            "<errorDescription>${Upnp.escape(description)}</errorDescription></UPnPError>" +
            "</detail></s:Fault></s:Body></s:Envelope>",
        status = 500,
    )

    // ------------------------------------------------------------------------------------ GENA

    private class Subscription(val sid: String, val service: String, val callbacks: List<String>, @Volatile var expiresAt: Long) {
        val seq = AtomicLong(0)
    }

    private fun subscribe(request: LocalRequest, path: String): LocalResponse {
        val service = path.removePrefix("/event/")
        if (service !in setOf(AVT, RCS, CMS)) return LocalResponse.text(404, "Not Found")
        val headers = request.headers.entries.associate { it.key.lowercase() to it.value }
        val timeoutSec = headers["timeout"]?.substringAfter("Second-", "")?.toLongOrNull()?.coerceIn(60, 7200) ?: 1800
        val sidHeader = headers["sid"]
        val now = System.currentTimeMillis()
        expire(now)
        val sub = if (sidHeader != null) {
            val existing = subscriptions[sidHeader] ?: return LocalResponse.text(412, "Precondition Failed")
            existing.expiresAt = now + timeoutSec * 1000
            existing
        } else {
            val callbacks = Regex("<([^>]+)>").findAll(headers["callback"].orEmpty()).map { it.groupValues[1] }
                .filter { it.startsWith("http://") }.toList()
            if (callbacks.isEmpty() || !headers["nt"].equals("upnp:event", ignoreCase = true)) {
                return LocalResponse.text(412, "Precondition Failed")
            }
            Subscription("uuid:${UUID.randomUUID()}", service, callbacks, now + timeoutSec * 1000).also {
                subscriptions[it.sid] = it
                // 订阅后立即发一次初始事件（SEQ 0），晚一点发，保证对方先收到 SUBSCRIBE 应答
                notifier.execute { Thread.sleep(200); send(it) }
            }
        }
        return LocalResponse(
            200, "text/plain", null, 0,
            mapOf("SID" to sub.sid, "TIMEOUT" to "Second-$timeoutSec", "Server" to Upnp.serverToken(product = "myBox/$modelNumber")),
        )
    }

    private fun unsubscribe(request: LocalRequest): LocalResponse {
        val sid = request.headers.entries.firstOrNull { it.key.equals("SID", true) }?.value
        return if (sid != null && subscriptions.remove(sid) != null) LocalResponse(200, "text/plain", null, 0)
        else LocalResponse.text(412, "Precondition Failed")
    }

    private fun expire(now: Long) {
        subscriptions.values.removeIf { it.expiresAt < now }
    }

    private fun notifyAll(service: String) {
        val now = System.currentTimeMillis()
        expire(now)
        subscriptions.values.filter { it.service == service }.forEach { sub -> notifier.execute { send(sub) } }
    }

    private fun send(sub: Subscription) {
        val body = eventBody(sub.service)
        val seq = sub.seq.getAndIncrement()
        for (cb in sub.callbacks) {
            val request = runCatching {
                Request.Builder().url(cb)
                    .method("NOTIFY", body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
                    .header("NT", "upnp:event").header("NTS", "upnp:propchange")
                    .header("SID", sub.sid).header("SEQ", seq.toString())
                    .build()
            }.getOrNull() ?: continue
            val ok = runCatching { http.newCall(request).execute().use { it.isSuccessful } }.getOrDefault(false)
            if (ok) return
        }
    }

    internal fun eventBody(service: String): String {
        val props: List<Pair<String, String>> = when (service) {
            AVT -> listOf("LastChange" to lastChange(
                "urn:schemas-upnp-org:metadata-1-0/AVT/",
                listOf(
                    "TransportState" to state.name,
                    "TransportStatus" to "OK",
                    "CurrentPlayMode" to "NORMAL",
                    "TransportPlaySpeed" to "1",
                    "NumberOfTracks" to if (currentUri.isEmpty()) "0" else "1",
                    "CurrentTrack" to if (currentUri.isEmpty()) "0" else "1",
                    "CurrentTrackDuration" to Upnp.formatTime(durationMs),
                    "CurrentMediaDuration" to Upnp.formatTime(durationMs),
                    "AVTransportURI" to currentUri,
                    "CurrentTrackURI" to currentUri,
                    "CurrentTransportActions" to currentActions(),
                ),
            ))
            RCS -> listOf("LastChange" to lastChange(
                "urn:schemas-upnp-org:metadata-1-0/RCS/",
                listOf("Volume" to volume.toString(), "Mute" to if (mute) "1" else "0"),
                channel = true,
            ))
            else -> listOf("SourceProtocolInfo" to "", "SinkProtocolInfo" to SINK_PROTOCOLS, "CurrentConnectionIDs" to "0")
        }
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            append("<e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\">")
            for ((k, v) in props) append("<e:property><").append(k).append('>').append(Upnp.escape(v)).append("</").append(k).append("></e:property>")
            append("</e:propertyset>")
        }
    }

    private fun lastChange(ns: String, values: List<Pair<String, String>>, channel: Boolean = false): String = buildString {
        append("<Event xmlns=\"").append(ns).append("\"><InstanceID val=\"0\">")
        for ((k, v) in values) {
            append('<').append(k)
            if (channel) append(" channel=\"Master\"")
            append(" val=\"").append(Upnp.escape(v)).append("\"/>")
        }
        append("</InstanceID></Event>")
    }

    companion object {
        const val PREFIX = "/dlna"
        private const val AVT = "AVTransport"
        private const val RCS = "RenderingControl"
        private const val CMS = "ConnectionManager"

        /** 能接收的格式：ExoPlayer 认得的都写上，控制端按它决定投不投。 */
        val SINK_PROTOCOLS = listOf(
            "video/mp4", "video/x-matroska", "video/webm", "video/mp2t", "video/quicktime", "video/x-flv", "video/x-msvideo",
            "application/vnd.apple.mpegurl", "application/x-mpegURL", "application/dash+xml",
            "audio/mpeg", "audio/mp4", "audio/aac", "audio/flac", "audio/ogg", "audio/wav",
            "image/jpeg", "image/png",
        ).joinToString(",") { "http-get:*:$it:*" } + ",http-get:*:video/*:*,http-get:*:audio/*:*"

        /** 生成新的 UDN（app 首次启动时调用一次并保存）。 */
        fun newUdn(): String = "uuid:${UUID.randomUUID()}"
    }
}
