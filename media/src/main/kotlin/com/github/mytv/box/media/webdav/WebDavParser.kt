package com.github.mytv.box.media.webdav

import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.internal.Xml
import com.github.mytv.box.media.internal.XmlElement
import okhttp3.HttpUrl
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** multistatus 里的一个资源。 */
data class DavResource(
    /** 解析后的绝对地址。 */
    val url: HttpUrl,
    /** URL 解码后的路径段（不含空段）。 */
    val segments: List<String>,
    val displayName: String?,
    val isCollection: Boolean,
    val contentLength: Long,
    val contentType: String?,
    val lastModified: Long?,
    val etag: String?,
)

/**
 * WebDAV `207 Multi-Status` 解析（RFC 4918 §14.16）。按命名空间 `DAV:` + 本地名匹配，前缀随意
 * （`D:`、`d:`、`lp1:`、无前缀都行）；只采用 2xx 的 `propstat`（404 的那段列的是缺失属性）；
 * `href` 可以是绝对路径、完整 URL 或相对路径，统一相对请求地址解析并 URL 解码。
 */
object WebDavParser {

    fun parse(bytes: ByteArray, requestUrl: HttpUrl): List<DavResource> {
        val root = try {
            Xml.parse(bytes, namespaceAware = true)
        } catch (e: Exception) {
            throw MediaException("WebDAV 返回的目录无法解析", MediaErrorKind.Protocol, cause = e)
        }
        if (!root.isDav("multistatus")) throw MediaException("WebDAV 返回的不是目录列表（multistatus）", MediaErrorKind.Protocol)
        return root.elements.filter { it.isDav("response") }.mapNotNull { parseResponse(it, requestUrl) }
    }

    private fun XmlElement.isDav(local: String): Boolean =
        localName.equals(local, ignoreCase = true) && (namespace.isEmpty() || namespace.equals("DAV:", ignoreCase = true))

    private fun XmlElement.davChild(local: String): XmlElement? = elements.firstOrNull { it.isDav(local) }

    private fun parseResponse(response: XmlElement, requestUrl: HttpUrl): DavResource? {
        val hrefText = response.davChild("href")?.text?.trim()?.takeIf(String::isNotEmpty) ?: return null
        // 整个 response 级别的 status（非 2xx 表示该资源不可用）
        response.davChild("status")?.text?.let { if (!isOk(it)) return null }
        val url = requestUrl.resolve(hrefText) ?: requestUrl.resolve(hrefText.replace(" ", "%20")) ?: return null
        var displayName: String? = null
        var collection = false
        var length = -1L
        var contentType: String? = null
        var modified: Long? = null
        var etag: String? = null
        for (propstat in response.elements.filter { it.isDav("propstat") }) {
            val status = propstat.davChild("status")?.text
            if (status != null && !isOk(status)) continue
            val prop = propstat.davChild("prop") ?: continue
            for (p in prop.elements) {
                if (!p.namespace.equals("DAV:", ignoreCase = true) && p.namespace.isNotEmpty()) continue
                when (p.localName.lowercase()) {
                    "displayname" -> p.text.trim().takeIf(String::isNotEmpty)?.let { displayName = it }
                    "resourcetype" -> if (p.elements.any { it.isDav("collection") }) collection = true
                    "getcontentlength" -> p.text.trim().toLongOrNull()?.let { length = it }
                    "getcontenttype" -> p.text.trim().takeIf(String::isNotEmpty)?.let { contentType = it }
                    "getlastmodified" -> parseDate(p.text)?.let { modified = it }
                    "creationdate" -> if (modified == null) parseDate(p.text)?.let { modified = it }
                    "getetag" -> p.text.trim().takeIf(String::isNotEmpty)?.let { etag = it }
                }
            }
        }
        // 有的服务器不给 resourcetype，但目录 href 以 / 结尾
        if (!collection && hrefText.endsWith("/") && length < 0 && contentType == null) collection = true
        if (contentType != null && contentType!!.startsWith("httpd/unix-directory")) collection = true
        return DavResource(
            url = url,
            segments = url.pathSegments.filter(String::isNotEmpty),
            displayName = displayName,
            isCollection = collection,
            contentLength = if (collection) -1 else length,
            contentType = contentType,
            lastModified = modified,
            etag = etag,
        )
    }

    private fun isOk(status: String): Boolean {
        val code = Regex("""\s(\d{3})(\s|$)""").find(" " + status.trim())?.groupValues?.get(1)?.toIntOrNull() ?: return true
        return code in 200..299
    }

    private val FALLBACK_FORMAT = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)

    /** RFC 1123（getlastmodified）、ISO 8601（creationdate）及几种常见变体；解析不了返回 null。 */
    fun parseDate(text: String): Long? {
        val t = text.trim()
        if (t.isEmpty()) return null
        runCatching { return ZonedDateTime.parse(t, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
        runCatching { return OffsetDateTime.parse(t).toInstant().toEpochMilli() }
        runCatching { return ZonedDateTime.parse(t, FALLBACK_FORMAT).toInstant().toEpochMilli() }
        runCatching { return java.time.Instant.parse(t).toEpochMilli() }
        return null
    }
}
