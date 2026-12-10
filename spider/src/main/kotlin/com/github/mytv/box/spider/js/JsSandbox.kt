package com.github.mytv.box.spider.js

import com.whl.quickjs.wrapper.JSObject
import com.whl.quickjs.wrapper.QuickJSContext
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * 一次性 JS 求值沙箱（`Spider.js.eval` / JS 源里的 `js.eval`）：每次新建 QuickJS 上下文，在专用线程上执行后销毁。
 * 不注入任何宿主能力（没有网络、没有存储）。结果是最后一个表达式的字符串形式，对象按 JSON 输出。
 */
object JsSandbox {

    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "js-sandbox").apply { isDaemon = true } }

    @JvmStatic
    fun evaluate(source: String, options: String?): CompletableFuture<String> {
        val future = CompletableFuture<String>()
        executor.execute {
            var ctx: QuickJSContext? = null
            try {
                QuickJs.ensureLoaded()
                ctx = QuickJSContext.create()
                val value = ctx.evaluate(source, "sandbox.js")
                future.complete(
                    when (value) {
                        null -> ""
                        is JSObject -> value.stringify()
                        else -> value.toString()
                    },
                )
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            } finally {
                runCatching { ctx?.destroy() }
            }
        }
        return future
    }
}
