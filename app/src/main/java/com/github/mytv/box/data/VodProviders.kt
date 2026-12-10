package com.github.mytv.box.data

import com.github.mytv.box.tvbox.Site
import com.github.mytv.box.tvbox.VodSourceProvider
import com.github.mytv.box.tvbox.VodSources
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 站点实现的注册表：苹果 CMS（type 0 / 1）内置，jar / js / py 爬虫与 type 4 接口由各自模块在启动时注册。
 * 按注册顺序挑第一个 [VodSourceProvider.supports] 的实现。
 */
class VodProviders {
    private val providers = CopyOnWriteArrayList<VodSourceProvider>(listOf(VodSources.cms))

    fun register(provider: VodSourceProvider) {
        providers.add(provider)
    }

    fun find(site: Site): VodSourceProvider? = providers.firstOrNull { it.supports(site) }

    fun isSupported(site: Site): Boolean = find(site) != null
}
