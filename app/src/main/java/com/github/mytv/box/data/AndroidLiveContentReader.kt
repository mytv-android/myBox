package com.github.mytv.box.data

import android.content.Context
import android.net.Uri
import com.github.mytv.box.tvbox.live.LiveContentReader
import java.io.FileNotFoundException

/** 系统文件选择器授权的直播列表，通过 ContentResolver 读取，不需要共享存储权限。 */
internal class AndroidLiveContentReader(private val context: Context) : LiveContentReader {
    override fun read(address: String): ByteArray =
        context.contentResolver.openInputStream(Uri.parse(address))?.use { it.readBytes() }
            ?: throw FileNotFoundException("文件不存在或授权已失效")
}
