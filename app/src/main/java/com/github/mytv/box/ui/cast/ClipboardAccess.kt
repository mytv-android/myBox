package com.github.mytv.box.ui.cast

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build

/**
 * 读剪贴板（设计稿 S17「剪贴板识别」）。Android 10 起只有拿到焦点的应用能读，Android 12 起每次读内容系统都会提示
 * 「已粘贴」——所以先只看描述（时间戳、类型，不触发提示），确认是新的一条文字再读内容。
 */
object ClipboardAccess {
    private fun manager(context: Context): ClipboardManager? = context.getSystemService(ClipboardManager::class.java)

    /** 剪贴板当前这条的时间戳；拿不到（Android 8 以下、空剪贴板）返回 null。 */
    fun stamp(context: Context): Long? {
        val desc = runCatching { manager(context)?.primaryClipDescription }.getOrNull() ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) desc.timestamp else null
    }

    /** 是不是文字，且没有标成敏感内容（密码管理器复制的密码会标 EXTRA_IS_SENSITIVE）。 */
    fun hasText(context: Context): Boolean {
        val desc = runCatching { manager(context)?.primaryClipDescription }.getOrNull() ?: return false
        if (Build.VERSION.SDK_INT >= 33 && desc.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true) return false
        return desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML) ||
            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)
    }

    fun read(context: Context): String? = runCatching {
        manager(context)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
    }.getOrNull()

    /** 读出来并识别成链接；不是文字或认不出链接返回 null。 */
    fun link(context: Context): ClipLink? = if (hasText(context)) ClipboardLinks.classify(read(context)) else null
}
