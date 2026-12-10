package com.github.mytv.box.ui.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.github.mytv.box.data.ExternalPlayer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder

/**
 * 交给外部播放器（规范 §5.8.3）：MX / Kodi 把请求头拼进地址（`url|k=v&k2=v2`），Reex 用 JSON extra，VLC 不传请求头。
 * 没装对应播放器时退回系统选择器（任何能播视频的应用）。
 */
object ExternalPlayers {
    /** 已安装的外部播放器（按规范里的顺序）。 */
    fun installed(context: Context): List<ExternalPlayer> = ExternalPlayer.entries.filter { packageOf(context, it) != null }

    private fun packageOf(context: Context, player: ExternalPlayer): String? = player.packages.firstOrNull { pkg ->
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    /** `url|k=v&k2=v2`（值做 URL 编码）。 */
    fun pipeUrl(url: String, headers: Map<String, String>): String =
        if (headers.isEmpty()) url
        else url + "|" + headers.entries.joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }

    fun intent(context: Context, player: ExternalPlayer?, url: String, headers: Map<String, String>, title: String): Intent {
        val pkg = player?.let { packageOf(context, it) }
        val target = when (player) {
            ExternalPlayer.MX, ExternalPlayer.Kodi -> pipeUrl(url, headers)
            else -> url
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse(target), "video/*")
            .putExtra("title", title)
            .putExtra(Intent.EXTRA_TITLE, title)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        when (player) {
            ExternalPlayer.Reex -> if (headers.isNotEmpty()) {
                intent.putExtra("reex.extra.http_header", JsonObject(headers.mapValues { JsonPrimitive(it.value) }).toString())
            }
            ExternalPlayer.MX -> {
                // MX 还认 headers 数组（k1, v1, k2, v2 …），两种都给
                if (headers.isNotEmpty()) intent.putExtra("headers", headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
            }
            else -> Unit
        }
        if (pkg != null) intent.setPackage(pkg)
        return intent
    }

    /** 打开；失败（没装、被禁用）时返回 false。 */
    fun open(context: Context, player: ExternalPlayer?, url: String, headers: Map<String, String>, title: String): Boolean {
        val intent = intent(context, player, url, headers, title)
        return try {
            context.startActivity(if (intent.`package` == null) Intent.createChooser(intent, "用其它播放器打开").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
