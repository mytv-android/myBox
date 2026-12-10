package com.github.mytv.box.remote.control

import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute

/**
 * 远程管理的局域网开关（设计稿 S19「允许局域网设备管理」/ S17「允许附近设备推送」）：
 * 关掉后非本机来的 `/action`、`/device`、管理页、文件管理都回 403；本机（127.0.0.1）不受影响。
 */
fun interface LanGate {
    fun allowed(): Boolean

    fun check(request: LocalRequest): LocalResponse? =
        if (RemoteSender.isLoopback(request.remoteAddress) || allowed()) null
        else LocalResponse.text(403, "远程管理已关闭")
}

/**
 * `/action`：TVBox 推送协议入口（规范 §5.13.5）。
 *
 * - 原版动作无论成败都回纯文本 `ok`；空请求（扫描探活）也回 `ok`。
 * - 带 `receipt=1`（myBox 之间）时回 JSON 回执：`{"ok":true,"handled":true}`。
 */
class ActionRoute(
    private val receiver: () -> RemoteReceiver?,
    private val gate: LanGate,
) : LocalRoute {
    override val prefix: String = "/action"

    override fun handle(request: LocalRequest): LocalResponse? {
        if (request.path != prefix) return null
        gate.check(request)?.let { return it }
        val params = request.params
        val action = params["do"]?.trim().orEmpty()
        val receipt = params["receipt"] == "1"
        val r = receiver()
        val from = RemoteSender.of(request)

        if (action == "status") {
            val now = r?.nowPlaying()
            return LocalResponse.text(200, now?.let { RemoteJson.encodeToString(NowPlaying.serializer(), it) } ?: "{}", JSON)
        }

        val result: RemoteResult = if (r == null || action.isEmpty()) RemoteResult(false, null) else runCatching {
            when (action) {
                "search" -> params["word"]?.trim()?.takeIf { it.isNotEmpty() }?.let { r.onSearch(it, from) }
                "api" -> url(params)?.let { r.onApi(LocalUrls.normalize(it), from) }
                "liveApi" -> url(params)?.let { r.onLiveApi(LocalUrls.normalize(it), from) }
                "danmuApi" -> url(params)?.let { r.onDanmuApi(LocalUrls.normalize(it), from) }
                "push" -> url(params)?.let {
                    val (u, headers) = PushUrl.parse(it)
                    r.onPush(LocalUrls.normalize(u), headers, from)
                }
                "vod" -> params["data"]?.let { data ->
                    r.onVod(RemoteJson.decodeFromString(VodPush.serializer(), data), from)
                }
                "key" -> RemoteKey.parse(params["key"])?.let { r.onKey(it, from) }
                "control" -> params["cmd"]?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    r.onControl(it, params["value"]?.trim()?.toLongOrNull(), from)
                }
                else -> null
            } ?: RemoteResult(false, "参数不完整或不支持：$action")
        }.getOrElse { RemoteResult(false, it.message ?: it.javaClass.simpleName) }

        return if (receipt) {
            LocalResponse.text(200, RemoteJson.encodeToString(Receipt.serializer(), Receipt(handled = result.handled, message = result.message)), JSON)
        } else {
            LocalResponse.text(200, "ok")
        }
    }

    private fun url(params: Map<String, String>): String? = params["url"]?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        const val JSON = "application/json; charset=utf-8"
    }
}

/** `GET /device`：myBox 之间互相报名字（原版 TVBox 没有这个路由，§8.2.1）。 */
class DeviceRoute(private val info: () -> DeviceInfo, private val gate: LanGate) : LocalRoute {
    override val prefix: String = "/device"

    override fun handle(request: LocalRequest): LocalResponse? {
        if (request.path != prefix) return null
        gate.check(request)?.let { return it }
        return LocalResponse.text(200, RemoteJson.encodeToString(DeviceInfo.serializer(), info()), ActionRoute.JSON)
    }
}

/** 管理网页（S19「手机浏览器里的管理页」）：`/` 与 `/index.html`，单文件，打包在 jar 资源里。 */
class PanelRoute(private val gate: LanGate) : LocalRoute {
    override val prefix: String = "/"

    private val page: ByteArray? by lazy {
        PanelRoute::class.java.getResourceAsStream("/mybox-remote/index.html")?.use { it.readBytes() }
    }

    override fun handle(request: LocalRequest): LocalResponse? {
        if (request.path != "/" && request.path != "/index.html") return null
        if (request.method != "GET" && request.method != "HEAD") return null
        gate.check(request)?.let { return it }
        val bytes = page ?: return LocalResponse.text(500, "管理页缺失")
        return LocalResponse(200, "text/html; charset=utf-8", bytes.inputStream(), bytes.size.toLong(), mapOf("Cache-Control" to "no-cache"))
    }
}
