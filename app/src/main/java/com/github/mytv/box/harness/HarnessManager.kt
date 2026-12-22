package com.github.mytv.box.harness

import android.content.Context
import com.github.mytv.box.AppContainer
import com.github.mytv.box.BuildConfig
import com.github.mytv.box.R
import com.github.mytv.box.harness.HarnessClientInfo
import com.github.mytv.box.harness.withHarnessUserAgent
import com.github.mytv.box.harness.ProviderProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** myHarness 的 Android 门面：模型 HTTP 客户端、密钥存储、工具网关与跨页面共享会话。 */
class HarnessManager(val context: Context, val container: AppContainer) {
    /** 模型请求专用客户端：走应用当前的 DNS / 代理，但不写磁盘缓存、不经过应用日志拦截器，读取超时放宽给流式回答。 */
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .followSslRedirects(true)
        .dns(container.appNetwork.dns)
        .proxySelector(container.appNetwork.proxySelector)
        .proxyAuthenticator(container.appNetwork.proxyAuthenticator)
        .build()
        .withHarnessUserAgent(BuildConfig.VERSION_NAME, context.getString(R.string.app_name))

    val store = HarnessStore(context)
    val providers = ProviderRegistry(http)
    val tools = HarnessTools(context, container)
    private val runtime = HarnessRuntime(providers, tools.registry)
    val session = HarnessSession(context, container, this)
    private val _pageContext = kotlinx.coroutines.flow.MutableStateFlow("首页")
    val pageContext: kotlinx.coroutines.flow.StateFlow<String> = _pageContext
    private val _providerRequest = kotlinx.coroutines.flow.MutableStateFlow(0)
    val providerRequest: kotlinx.coroutines.flow.StateFlow<Int> = _providerRequest

    /** 从悬浮迷你面板请求下一次进入全屏时直接打开模型服务。 */
    fun requestProviders() {
        _providerRequest.value += 1
    }

    fun consumeProviderRequest() {
        _providerRequest.value = 0
    }

    fun setPageContext(label: String) {
        tools.pageContext = label
        _pageContext.value = label
    }

    fun run(request: HarnessRunRequest, approvals: HarnessApprovals): Flow<HarnessEvent> = runtime.run(request, approvals)

    suspend fun testConnection(profile: ProviderProfile, apiKey: String? = null): ConnectionTest {
        val key = apiKey?.takeIf { it.isNotBlank() } ?: store.apiKey(profile.id)
        val result = providers.provider(profile.kind).testConnection(profile, key)
        store.updateProfile(profile.id) { p ->
            p.copy(
                lastTest = result.message,
                availableModels = result.models.ifEmpty { p.availableModels }.take(200),
            )
        }
        return result
    }

    suspend fun fetchModels(profile: ProviderProfile, apiKey: String? = null): Result<List<String>> = try {
        val key = apiKey?.takeIf { it.isNotBlank() } ?: store.apiKey(profile.id)
        val models = providers.provider(profile.kind).listModels(profile, key)
        if (models.isNotEmpty()) store.updateProfile(profile.id) { it.copy(availableModels = models.take(200)) }
        Result.success(models)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
}
