package com.github.mytv.box.spider

import android.content.Context
import com.github.catvod.Runtime
import com.github.catvod.net.OkHttp
import com.github.mytv.box.spider.py.PythonEngine
import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.SourceEnv
import com.github.mytv.box.tvbox.VodSource
import com.github.mytv.box.tvbox.VodSourceProvider
import okhttp3.OkHttpClient

/**
 * type 3 爬虫站点（jar / JS / drpy2 / Python）与 type 4 HTTP API 站点的 [VodSourceProvider]。
 *
 * 用法（app 侧）：
 * ```
 * val spiders = SpiderVodSourceProvider(applicationContext, okHttpClient, pythonEngine = ComponentPythonEngine(components))
 * localServer.register(spiders.proxyRoute)          // 爬虫的 /proxy
 * providers = listOf(cmsProvider, spiders)
 * ```
 *
 * - [context]：任意 Context，内部只保留 applicationContext；构造时初始化爬虫运行时（`Init` / `Runtime`）；
 * - [client]：宿主的 OkHttpClient（DNS、代理、UA 拦截器等），jar / JS 爬虫的网络请求都以它为基础；
 * - [pythonEngine]：app 的 `ComponentPythonEngine`（按需下载 Python 组件）；为 null 时 `.py` 站点不被 [supports]（交给后续 provider 或显示不支持）。
 *
 * 切换配置时调用 [destroyAll]；不同配置的同名站点会按 jar 地址区分实例。
 */
class SpiderVodSourceProvider @JvmOverloads constructor(
    context: Context,
    client: OkHttpClient,
    private val pythonEngine: PythonEngine? = null,
) : VodSourceProvider {

    private val app: Context = context.applicationContext ?: context

    /** 爬虫实例登记处（代理分发、解析扩展）。 */
    val registry: SpiderRegistry

    /** 本地服务的 `/proxy` 路由，注册到本地 HTTP 服务即可。 */
    val proxyRoute: SpiderProxyRoute

    init {
        Runtime.set(app)
        OkHttp.set(client)
        registry = SpiderRegistry(app, pythonEngine)
        proxyRoute = SpiderProxyRoute(registry)
    }

    override fun supports(site: Site): Boolean = when (SpiderSpecs.kindOf(site)) {
        null -> false
        SpiderKind.PY -> pythonEngine != null
        else -> true
    }

    override fun create(site: Site, env: SourceEnv): VodSource = when (val kind = SpiderSpecs.kindOf(site)) {
        SpiderKind.REMOTE -> RemoteVodSource(site, env.client)
        SpiderKind.NODE -> NodeVodSource(site, env.client)
        null -> throw IllegalArgumentException("「${site.name}」不是爬虫站点")
        else -> SpiderVodSource(site, kind, env, registry)
    }

    /** `parses[].type = 2`：jar 里的 `com.github.catvod.parser.Json<key>`（阻塞，需在 IO 线程）。 */
    fun jsonExt(key: String, jxs: LinkedHashMap<String, String>, url: String): String? = registry.jsonExt(key, jxs, url)

    /** `parses[].type = 3`：jar 里的 `com.github.catvod.parser.Mix<key>`（阻塞，需在 IO 线程）。 */
    fun jsonExtMix(key: String, jxs: LinkedHashMap<String, String>, url: String, name: String, flag: String): String? =
        registry.jsonExtMix(key, jxs, url, name, flag)

    /** 销毁所有爬虫实例（切换配置 / 退出时）。 */
    fun destroyAll() = registry.destroyAll()
}
