package com.github.mytv.box.vod.download

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * HLS 播放列表的最小解析与改写（下载用）：
 * - 主列表（`#EXT-X-STREAM-INF`）挑码率最高的变体；
 * - 媒体列表里的分片、`#EXT-X-KEY` 的密钥、`#EXT-X-MAP` 的初始化分片都换成本地相对文件名；
 *   同一个地址（`#EXT-X-BYTERANGE` 按字节段切同一个文件）只下载一次、映射到同一个本地文件；
 * - 其余标签原样保留，播放器读本地列表时行为与远端一致。
 */
object M3u8 {
    data class Variant(val url: String, val bandwidth: Long, val width: Int, val height: Int)

    /** 需要下载的一个文件。[localName] 是写进改写后列表里的相对路径。 */
    data class Resource(val url: String, val localName: String, val kind: Kind)

    enum class Kind { SEGMENT, KEY, MAP }

    data class Rewritten(val playlist: String, val resources: List<Resource>) {
        val segments: List<Resource> get() = resources.filter { it.kind == Kind.SEGMENT }
    }

    fun isPlaylist(text: String): Boolean = text.trimStart('﻿', ' ', '\n', '\r', '\t').startsWith("#EXTM3U")

    fun isMaster(text: String): Boolean = text.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF") }

    /** 主列表里的全部变体（地址已解析为绝对地址）。 */
    fun variants(text: String, baseUrl: String): List<Variant> {
        val out = ArrayList<Variant>()
        var pending: Map<String, String>? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                pending = attributes(line.substringAfter(':', ""))
                continue
            }
            if (line.startsWith("#")) continue
            val attrs = pending ?: continue
            pending = null
            val res = attrs["RESOLUTION"]?.split('x', 'X')
            out += Variant(
                url = resolve(baseUrl, line),
                bandwidth = attrs["BANDWIDTH"]?.toLongOrNull() ?: attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0,
                width = res?.getOrNull(0)?.toIntOrNull() ?: 0,
                height = res?.getOrNull(1)?.toIntOrNull() ?: 0,
            )
        }
        return out
    }

    /** 画面最大优先，其次码率最高。 */
    fun best(variants: List<Variant>): Variant? =
        variants.maxWithOrNull(compareBy<Variant> { it.width.toLong() * it.height }.thenBy { it.bandwidth })

    /** 改写媒体列表：分片 `seg_00001.ts`、密钥 `key_1.key`、初始化分片 `init_1.mp4`。 */
    fun rewrite(text: String, baseUrl: String): Rewritten {
        val resources = LinkedHashMap<String, Resource>()
        var segIndex = 0
        var keyIndex = 0
        var mapIndex = 0
        fun local(url: String, kind: Kind): String = resources.getOrPut(url) {
            val name = when (kind) {
                Kind.SEGMENT -> "seg_%05d%s".format(++segIndex, extension(url, ".ts"))
                Kind.KEY -> "key_${++keyIndex}.key"
                Kind.MAP -> "init_${++mapIndex}${extension(url, ".mp4")}"
            }
            Resource(url, name, kind)
        }.localName

        val out = StringBuilder()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> continue
                line.startsWith("#EXT-X-KEY") || line.startsWith("#EXT-X-SESSION-KEY") -> {
                    val attrs = attributes(line.substringAfter(':', ""))
                    val uri = attrs["URI"]
                    if (uri.isNullOrEmpty() || attrs["METHOD"].equals("NONE", ignoreCase = true) || uri.startsWith("skd:")) {
                        out.append(line)
                    } else {
                        out.append(replaceUri(line, local(resolve(baseUrl, uri), Kind.KEY)))
                    }
                }
                line.startsWith("#EXT-X-MAP") -> {
                    val uri = attributes(line.substringAfter(':', ""))["URI"]
                    out.append(if (uri.isNullOrEmpty()) line else replaceUri(line, local(resolve(baseUrl, uri), Kind.MAP)))
                }
                line.startsWith("#") -> out.append(line)
                else -> out.append(local(resolve(baseUrl, line), Kind.SEGMENT))
            }
            out.append('\n')
        }
        return Rewritten(out.toString(), resources.values.toList())
    }

    /** `KEY=VALUE,KEY="VALUE, with comma"` 形式的属性表。 */
    fun attributes(text: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        var i = 0
        while (i < text.length) {
            val eq = text.indexOf('=', i)
            if (eq < 0) break
            val key = text.substring(i, eq).trim().trimStart(',').trim()
            var j = eq + 1
            val value: String
            if (j < text.length && text[j] == '"') {
                val end = text.indexOf('"', j + 1).let { if (it < 0) text.length else it }
                value = text.substring(j + 1, end)
                j = end + 1
                while (j < text.length && text[j] != ',') j++
            } else {
                val end = text.indexOf(',', j).let { if (it < 0) text.length else it }
                value = text.substring(j, end).trim()
                j = end
            }
            if (key.isNotEmpty()) out[key.uppercase()] = value
            i = j + 1
        }
        return out
    }

    private fun replaceUri(line: String, newUri: String): String =
        line.replace(Regex("URI=\"[^\"]*\""), "URI=\"$newUri\"").let {
            if (it != line) it else line.replace(Regex("URI=[^,]*"), "URI=\"$newUri\"")
        }

    fun resolve(base: String, ref: String): String {
        if (Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://").containsMatchIn(ref)) return ref
        val baseUrl = base.toHttpUrlOrNull() ?: return ref
        return baseUrl.resolve(ref)?.toString() ?: ref
    }

    private val EXT = Regex("\\.([A-Za-z0-9]{1,5})$")

    /** 地址路径的扩展名（只认常见的媒体扩展名），认不出时用 [fallback]。 */
    private fun extension(url: String, fallback: String): String {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: url.substringBefore('?').substringBefore('#')
        val ext = EXT.find(path)?.groupValues?.get(1)?.lowercase() ?: return fallback
        return if (ext in MEDIA_EXT) ".$ext" else fallback
    }

    private val MEDIA_EXT = setOf("ts", "m4s", "mp4", "m4v", "m4a", "aac", "mp3", "ac3", "ec3", "vtt", "webvtt", "cmfv", "cmfa", "fmp4", "mpegts")
}
