package com.github.mytv.box.tvbox

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.URI

class TvBoxConfigLoader(
    private val client: OkHttpClient,
    /** Android 的系统文档 / SAF 读取器；纯 JVM 测试不传时仍只读 file://。 */
    private val localContent: ((String) -> ByteArray)? = null,
) {

    /** Download (IO dispatcher), decode, parse. Throws TvBoxException with a readable Chinese message on failure.
     *
     *  支持 `地址;pk;密钥`（AES-ECB 密文配置，规范 §3.1.1）、无 scheme 自动补 `http://`、`file://` 本地文件。
     *  相对路径以重定向后的最终地址为基准。 */
    suspend fun load(url: String): ConfigDocument = withContext(Dispatchers.IO) {
        val input = url.trim()
        if (input.isEmpty()) throw TvBoxException("配置地址为空")
        val address = input.substringBefore(PK_SEP).trim()
        val key = input.substringAfter(PK_SEP, "").trim().takeIf(String::isNotEmpty)

        val (bytes, baseUrl) = if (isLocal(address)) {
            readLocal(address)
        } else {
            download(normalize(address))
        }
        if (bytes.isEmpty()) throw TvBoxException("配置内容为空")
        val text = TvBoxConfigParser.decodeText(bytes, key)
        when (val doc = TvBoxConfigParser.parse(text, baseUrl)) {
            is ConfigDocument.Single -> ConfigDocument.Single(resolveIncludes(doc.config))
            else -> doc
        }
    }

    /**
     * 拉取 `rules`/`headers`/`proxy`/`doh` 里的外部 JSON 并合并（规范 §3.1.1 第 4 条）。
     * 单个引用失败只跳过；外部文件里再出现的引用继续拉取，总数不超过 [MAX_INCLUDES]，重复地址只拉一次。
     */
    suspend fun resolveIncludes(config: TvBoxConfig): TvBoxConfig {
        var current = config
        val seen = HashSet<String>()
        var budget = MAX_INCLUDES
        while (current.includes.isNotEmpty()) {
            val pending = current.includes
            current = current.copy(includes = emptyList())
            for (include in pending) {
                if (!seen.add(include.key + "|" + include.url) || budget <= 0) continue
                budget--
                val text = fetchInclude(include.url) ?: continue
                current = TvBoxConfigParser.mergeInclude(current, include, text)
            }
        }
        return current
    }

    private suspend fun fetchInclude(url: String): String? {
        val bytes = if (isLocal(url)) {
            runCatching { readLocal(url).first }.getOrNull()
        } else {
            val httpUrl = normalize(url).toHttpUrlOrNull() ?: return null
            val body = try {
                client.fetch(Http.request(httpUrl))
            } catch (_: IOException) {
                return null
            }
            body.takeIf { it.isSuccessful }?.bytes
        } ?: return null
        return TvBoxConfigParser.decodeText(bytes)
    }

    private suspend fun download(address: String): Pair<ByteArray, String> {
        val httpUrl = address.toHttpUrlOrNull() ?: throw TvBoxException("配置地址无效：$address")
        val body = try {
            client.fetch(Http.request(httpUrl))
        } catch (e: IOException) {
            throw TvBoxException("配置下载失败：${Http.describe(e)}", e)
        }
        if (!body.isSuccessful) throw TvBoxException("配置下载失败：服务器返回 HTTP ${body.code}")
        return body.bytes to body.finalUrl
    }

    private fun readLocal(address: String): Pair<ByteArray, String> {
        localContent?.let { reader ->
            val bytes = try {
                reader(address)
            } catch (e: IOException) {
                throw TvBoxException("无法读取本机文件或文件授权已失效，请重新选择：$address", e)
            } catch (e: SecurityException) {
                throw TvBoxException("没有读取本机文件的授权，请重新选择所在文件夹：$address", e)
            }
            return bytes to address
        }
        if (address.startsWith("content:", ignoreCase = true)) throw TvBoxException("这个版本不支持系统文档地址")
        val path = if (address.startsWith("file://", ignoreCase = true)) address.substring("file://".length) else address
        // File(URI) 能处理 %20 与 Windows 盘符；中文/空格等非法 URI 字符时退回直接取路径
        val file = try {
            File(URI(address))
        } catch (_: Exception) {
            File(path)
        }
        val bytes = try {
            file.readBytes()
        } catch (e: IOException) {
            throw TvBoxException("无法读取本地配置：$path", e)
        } catch (e: SecurityException) {
            throw TvBoxException("没有权限读取本地配置：$path", e)
        }
        return bytes to address
    }

    private fun isLocal(address: String): Boolean =
        address.startsWith("file://", ignoreCase = true) || address.startsWith("content:", ignoreCase = true) || address.startsWith("/")

    private fun normalize(address: String): String =
        if (Regex("^[A-Za-z][A-Za-z0-9+.\\-]*://").containsMatchIn(address)) address else "http://$address"

    private companion object {
        const val PK_SEP = ";pk;"
        const val MAX_INCLUDES = 16
    }
}
