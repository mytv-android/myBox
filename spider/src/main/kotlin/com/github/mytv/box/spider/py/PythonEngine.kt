package com.github.mytv.box.spider.py

import android.content.Context
import com.github.catvod.crawler.Spider

/**
 * Python 爬虫引擎（规范 §7.13）。`:spider` 只定义接口；Chaquopy 实现是运行组件（components/python 的
 * `com.github.mytv.box.component.python.PythonComponent`），不随 app 安装，app 用 DexClassLoader 加载下载来的组件。
 * 组件按本接口调用，改动签名就要换组件的 compat（components/components.properties）。
 *
 * 返回的 [Spider] 遵循与 jar 爬虫相同的方法契约；`proxy(params)` 返回 pyramid 的 5 元组
 * `[status, mime, body, headers, base64Flag]`（规范 §7.13.9.5）。
 */
interface PythonEngine {
    /**
     * 创建并初始化一个 Python 爬虫（阻塞，调用方保证在 IO 线程）。
     * [api] 是已解析为绝对地址的 `.py`（http(s) 或 `file://`），[ext] 为站点 ext 文本。
     */
    fun create(context: Context, siteKey: String, api: String, ext: String): Spider
}

/**
 * 运行时要先下载才能用的引擎（组件十几 MB）：下载单独计时，不占用「加载爬虫」的时限，
 * 否则网络慢时第一次打开 .py 站点总是报「爬虫加载超时」。
 */
interface PreparableEngine {
    /** 阻塞到运行时就绪；已经就绪时立即返回。 */
    fun prepare()
}
