package com.github.mytv.box.share

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 分享进来的字幕：交给正在播放的页面（播放页订阅 [com.github.mytv.box.AppContainer.subtitleInbox]）。 */
class SharedSubtitle(val bytes: ByteArray, val name: String)

/** 从外面进来的一件事：分享的链接 / 文字、「用 myBox 打开」的文件、myBox 自己的深链接。 */
sealed interface Incoming {
    /** 一个链接（http(s)、magnet、thunder、ed2k）。[title] 是分享时带的标题。 */
    data class Link(val url: String, val title: String? = null) : Incoming

    /** 一个本机文件（content:// 或 file://）。 */
    data class File(val uri: Uri, val mime: String?, val name: String) : Incoming

    /** 没有链接的文字：当搜索关键字。 */
    data class Text(val text: String) : Incoming

    /** `mybox://…` 深链接（桌面小组件、长按图标、Watch Next）。 */
    data class DeepLink(val uri: Uri) : Incoming
}

/**
 * 外部进来的事的收件箱：MainActivity 收到 Intent 就放进来，MyBoxApp 取走处理（深链接直接跳转，
 * 链接和文件弹出「收到一个链接」面板）。一次只处理一件，新的覆盖旧的。
 */
class ShareInbox {
    private val _pending = MutableStateFlow<Incoming?>(null)
    val pending: StateFlow<Incoming?> = _pending.asStateFlow()

    fun offer(item: Incoming?) {
        if (item != null) _pending.value = item
    }

    /** 处理完了就清掉（只清掉同一件，防止处理期间又来了新的被误删）。 */
    fun consume(item: Incoming) {
        _pending.compareAndSet(item, null)
    }

    companion object {
        const val SCHEME = "mybox"

        /** Intent → 收件箱条目；不是外部进来的（普通启动）返回 null。 */
        fun parse(context: Context, intent: Intent?): Incoming? {
            intent ?: return null
            return when (intent.action) {
                Intent.ACTION_SEND -> {
                    val stream = intent.streamUri()
                    if (stream != null) {
                        fileOf(context, stream, intent.type)
                    } else {
                        val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()?.takeIf { it.isNotEmpty() }
                        // 聊天里分享过来的 mybox:// 链接按深链接处理（导入等），不走「收到一个链接」的抓取预览
                        DeepLinks.extract(text)?.let { return Incoming.DeepLink(Uri.parse(it)) }
                        val link = ShareClassifier.extractLink(text)
                        when {
                            link != null -> Incoming.Link(link, subject ?: text.replace(link, "").trim().takeIf { it.isNotEmpty() }?.take(40))
                            text.isNotEmpty() -> Incoming.Text(text.take(80))
                            else -> null
                        }
                    }
                }
                Intent.ACTION_VIEW -> {
                    val data = intent.data ?: return null
                    when (data.scheme?.lowercase()) {
                        SCHEME -> Incoming.DeepLink(data)
                        "http", "https", "magnet", "thunder", "ed2k" -> Incoming.Link(data.toString())
                        "content", "file" -> fileOf(context, data, intent.type)
                        else -> null
                    }
                }
                else -> intent.data?.takeIf { it.scheme == SCHEME }?.let { Incoming.DeepLink(it) }
            }
        }

        @Suppress("DEPRECATION")
        private fun Intent.streamUri(): Uri? =
            if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else getParcelableExtra(Intent.EXTRA_STREAM)

        private fun fileOf(context: Context, uri: Uri, type: String?): Incoming.File {
            val name = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "文件"
            val mime = type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
            return Incoming.File(uri, mime, name)
        }
    }
}
