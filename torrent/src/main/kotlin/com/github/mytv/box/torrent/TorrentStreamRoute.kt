package com.github.mytv.box.torrent

import com.github.mytv.box.server.RangeResponse
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute

/**
 * 本地服务路由 `/torrent/<infohash>/<文件序号>/<文件名>`：按 Range 边下边读。
 * 地址里带文件名，播放器靠扩展名认容器；投屏到其它设备时它们也能从这里拉流。
 */
class TorrentStreamRoute(private val engine: TorrentEngine) : LocalRoute {
    override val prefix: String = PREFIX

    override fun handle(request: LocalRequest): LocalResponse? {
        val parts = request.path.removePrefix(PREFIX).trim('/').split('/')
        if (parts.size < 2) return null
        val hash = parts[0]
        val index = parts[1].toIntOrNull() ?: return null
        val (_, file) = engine.fileInfo(hash, index) ?: return LocalResponse.text(404, "种子已关闭")
        return RangeResponse.of(request, file.size, engine.mimeType(file)) { start, length ->
            engine.openStream(hash, index, start, length)
        }
    }

    companion object {
        const val PREFIX = "/torrent"
    }
}
