package com.github.mytv.box.tvbox

import java.io.InputStream

// ---------------------------------------------------------------------------------------------
// 本地 HTTP 服务的契约（规范 §5.9 / §8.2 / §8.8）。
//
// TVBox 生态里只有一个本地端口（默认 9978，被占用时依次 +1）：爬虫的 `/proxy`（jar 的 Proxy、
// JS 的 proxy、py 的 localProxy）、远程管理（推送配置 / 搜索 / 播放地址、文件浏览）都挂在上面。
// 服务端实现与各路由分属不同模块，这里只定义它们之间的接口：
// - 服务端在启动后把实际端口写进 [LocalEndpoint.port]；
// - 各模块向服务端注册 [LocalRoute]，服务端按路径前缀分发，第一个返回非 null 的路由生效。
// ---------------------------------------------------------------------------------------------

/** 本地服务的地址。爬虫的 `getProxyUrl()` / `Proxy.getUrl()` 都从这里取。 */
object LocalEndpoint {
    const val DEFAULT_PORT = 9978

    /** 服务端启动成功后写入实际端口；未启动时为 [DEFAULT_PORT]。 */
    @Volatile
    var port: Int = DEFAULT_PORT

    /** `http://127.0.0.1:<port>`。[local] = false 时用局域网地址（推送给其它设备用），由服务端填 [lanHost]。 */
    fun baseUrl(local: Boolean = true): String = "http://${if (local) "127.0.0.1" else lanHost ?: "127.0.0.1"}:$port"

    /** 爬虫代理入口：`http://127.0.0.1:<port>/proxy`。 */
    fun proxyUrl(local: Boolean = true): String = baseUrl(local) + "/proxy"

    @Volatile
    var lanHost: String? = null
}

data class LocalRequest(
    val method: String,
    /** 不含查询串的路径，如 `/proxy`。 */
    val path: String,
    /** 查询参数（已解码）；POST 表单参数也合并进来。 */
    val params: Map<String, String>,
    val headers: Map<String, String>,
    /** 原始请求体（非表单的 POST / PUT），没有为 null。超过 4 MB 的请求体不放内存，见 [bodyFile]。 */
    val body: ByteArray? = null,
    /** 大请求体（文件上传）落在临时文件里；请求处理完后服务端会删除它。 */
    val bodyFile: java.io.File? = null,
    /** 对端地址（远程管理记录「谁发来的」）。 */
    val remoteAddress: String? = null,
)

class LocalResponse(
    val status: Int,
    val mimeType: String,
    val body: InputStream?,
    /** -1 = 未知长度（分块传输）。 */
    val length: Long = -1,
    val headers: Map<String, String> = emptyMap(),
) {
    companion object {
        fun text(status: Int, text: String, mimeType: String = "text/plain; charset=utf-8"): LocalResponse {
            val bytes = text.toByteArray(Charsets.UTF_8)
            return LocalResponse(status, mimeType, bytes.inputStream(), bytes.size.toLong())
        }

        fun redirect(location: String): LocalResponse =
            LocalResponse(302, "text/plain", null, 0, mapOf("Location" to location))
    }
}

/** 一条路由：[prefix] 匹配路径前缀（如 `/proxy`）；[handle] 返回 null 表示不处理，交给下一条。 */
interface LocalRoute {
    val prefix: String
    fun handle(request: LocalRequest): LocalResponse?
}
