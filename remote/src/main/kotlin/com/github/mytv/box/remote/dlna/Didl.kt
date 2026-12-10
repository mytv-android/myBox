package com.github.mytv.box.remote.dlna

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/** DIDL-Lite 里我们关心的部分：标题、地址、请求头（§5.13.3）、封面、时长。 */
data class DidlItem(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val albumArt: String? = null,
    val durationMs: Long? = null,
)

/**
 * DIDL-Lite 元数据（规范 §5.13.3）。
 *
 * TVBox 的做法：`<res>` 带不了 HTTP 头，就把播放头序列化成 JSON 放进 `<dc:description>`。
 * 普通渲染器会忽略它；myBox 作为渲染器时从这里读回请求头（兼容存量 TVBox 投屏）。
 */
object Didl {
    fun build(item: DidlItem): String {
        val headers = if (item.headers.isEmpty()) "" else
            JsonObject(item.headers.mapValues { JsonPrimitive(it.value) }).toString()
        val mime = item.mimeType ?: "video/*"
        val duration = item.durationMs?.takeIf { it > 0 }?.let { " duration=\"${Upnp.formatTime(it)}.000\"" }.orEmpty()
        return buildString {
            append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
            append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
            append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
            append("<item id=\"0\" parentID=\"-1\" restricted=\"0\">")
            append("<dc:title>").append(Upnp.escape(item.title)).append("</dc:title>")
            append("<dc:creator></dc:creator>")
            append("<upnp:class>object.item.videoItem</upnp:class>")
            if (headers.isNotEmpty()) append("<dc:description>").append(Upnp.escape(headers)).append("</dc:description>")
            item.albumArt?.let { append("<upnp:albumArtURI>").append(Upnp.escape(it)).append("</upnp:albumArtURI>") }
            append("<res protocolInfo=\"http-get:*:").append(Upnp.escape(mime)).append(":*\"").append(duration).append(">")
            append(Upnp.escape(item.url))
            append("</res></item></DIDL-Lite>")
        }
    }

    /** 解析失败返回 null（很多控制端会发空元数据或不规范的 XML）。 */
    fun parse(metadata: String?, fallbackUrl: String? = null): DidlItem? {
        val text = metadata?.trim().orEmpty()
        if (text.isEmpty() || text == "NOT_IMPLEMENTED") {
            return fallbackUrl?.let { DidlItem(title = titleFromUrl(it), url = it) }
        }
        val doc = runCatching { Upnp.parseXml(text) }.getOrNull()
            ?: return fallbackUrl?.let { DidlItem(title = titleFromUrl(it), url = it) }
        val item = doc.documentElement.descendant("item") ?: doc.documentElement
        val res = item.children("res").firstOrNull()
        val url = res?.textContent?.trim().takeUnless { it.isNullOrEmpty() } ?: fallbackUrl ?: return null
        val protocol = res?.getAttribute("protocolInfo").orEmpty()
        val mime = protocol.split(':').getOrNull(2)?.takeIf { it.isNotBlank() && it != "*" && it != "video/*" }
        val headers = item.childText("description")?.let(::parseHeaders).orEmpty()
        return DidlItem(
            title = item.childText("title")?.takeIf { it.isNotEmpty() } ?: titleFromUrl(url),
            url = url,
            headers = headers,
            mimeType = mime,
            albumArt = item.childText("albumArtURI"),
            durationMs = res?.getAttribute("duration")?.let(Upnp::parseTime),
        )
    }

    private fun parseHeaders(text: String): Map<String, String> {
        if (!text.startsWith("{")) return emptyMap()
        return runCatching {
            Json.parseToJsonElement(text).jsonObject.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    private fun titleFromUrl(url: String): String =
        url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifBlank { url }
}
