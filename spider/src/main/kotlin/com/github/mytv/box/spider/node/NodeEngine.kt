package com.github.mytv.box.spider.node

import java.io.File

/**
 * CatVodOpen Node 源的运行时。`:spider` 只定义接口；实现在运行组件 `components/node` 的
 * `com.github.mytv.box.component.node.NodeComponent`（nodejs-mobile 的 libnode + 控制脚本），
 * 不随 app 安装，app 用 DexClassLoader 加载下载来的组件。组件按本接口调用，改动签名要换
 * `components/components.properties` 里的 `node.compat`。
 *
 * 一个进程只起一个 Node：同一时间只跑一条源，换源时先 `stop()` 旧源再 `start()` 新源。
 * 源本身由 app 下载、校验 md5 后放在 `sourceDir/index.js`；Node 进程的工作目录会切到 `sourceDir`。
 */
interface NodeEngine {
    /**
     * 启动 Node（首次）并加载 `sourceDir/index.js`，返回本地服务根地址（如 `http://127.0.0.1:23145`）。
     * [preferredPort] 是希望源监听的本机端口（缓存里的站点地址沿用同一个端口，尽量别变）。
     * 阻塞，调用方保证在 IO 线程。
     */
    fun load(hostScript: File, sourceDir: File, preferredPort: Int): String

    /** 卸载当前源（Node 进程保留，供下一条源复用）。 */
    fun unload()
}
