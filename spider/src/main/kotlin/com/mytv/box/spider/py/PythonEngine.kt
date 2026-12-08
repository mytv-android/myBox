package com.mytv.box.spider.py

import android.content.Context
import com.github.catvod.crawler.Spider

/**
 * Python 爬虫引擎（规范 §7.13）。`:spider` 只定义接口，Chaquopy 实现在 `:spider-py`
 * （`com.mytv.box.spider.py.ChaquopyEngine`）——不引入它的 app 不会带上 Python 运行时。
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
