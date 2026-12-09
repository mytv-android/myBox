package com.mytv.box.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.mytv.box.BuildConfig
import com.mytv.box.component.DeviceAbi
import com.mytv.box.data.UpdateChannel
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** CI 生成的 update.json（.github/workflows/build.yml，schema = mybox.update）。 */
@Serializable
data class UpdateManifest(
    val schema: String = "",
    val channel: String = "stable",
    val versionCode: Int,
    val versionName: String,
    val tag: String,
    val publishedAt: String = "",
    val minSdk: Int = 24,
    /** 旧格式的默认安装包（以前是通用包）；现在只发单 ABI 包，看 [packages]。 */
    val apk: ApkAsset? = null,
    /** 包名 → ABI（arm64-v8a / armeabi-v7a / x86 / x86_64）→ 安装包。 */
    val packages: Map<String, Map<String, ApkAsset>> = emptyMap(),
    val notes: List<String> = emptyList(),
)

@Serializable
data class ApkAsset(val url: String, val size: Long = 0, val sha256: String)

sealed interface UpdateCheck {
    data object Disabled : UpdateCheck
    data class UpToDate(val latest: UpdateManifest) : UpdateCheck
    data class Available(val manifest: UpdateManifest, val asset: ApkAsset, val releaseUrl: String) : UpdateCheck
}

sealed interface DownloadProgress {
    data class Running(val read: Long, val total: Long) : DownloadProgress
    data class Done(val file: File) : DownloadProgress
}

class UpdateRepository(
    private val context: Context,
    private val okHttp: OkHttpClient,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val repo = BuildConfig.UPDATE_REPO
    private val dir get() = File(context.cacheDir, "updates")

    /** 调试版的包名带 .debug、用调试签名，装不上正式包，也不该被正式包覆盖，所以不检查。 */
    val enabled: Boolean get() = !BuildConfig.DEBUG

    suspend fun check(channel: UpdateChannel): UpdateCheck = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext UpdateCheck.Disabled
        val manifestUrl = when (channel) {
            UpdateChannel.Stable -> "https://github.com/$repo/releases/latest/download/update.json"
            UpdateChannel.Dev -> latestPrereleaseManifest() ?: "https://github.com/$repo/releases/latest/download/update.json"
        }
        val manifest = json.decodeFromString(UpdateManifest.serializer(), get(manifestUrl))
        val releaseUrl = "https://github.com/$repo/releases/tag/${manifest.tag}"
        val asset = pickAsset(manifest)
        if (manifest.versionCode <= BuildConfig.VERSION_CODE || manifest.minSdk > Build.VERSION.SDK_INT || asset == null) {
            UpdateCheck.UpToDate(manifest)
        } else {
            UpdateCheck.Available(manifest, asset, releaseUrl)
        }
    }

    /**
     * 按正在运行的 ABI 选安装包（32 位用户态的电视盒子装的是 armeabi-v7a 包，就继续更新 armeabi-v7a），
     * 没有再按设备支持的 ABI 顺序找；旧格式的清单才有通用包。
     */
    private fun pickAsset(m: UpdateManifest): ApkAsset? = pickAsset(m, context.packageName, DeviceAbi.current(context), Build.SUPPORTED_ABIS.toList())

    /** 测试版：取最新的一个发布（含预发布）里的 update.json。 */
    private fun latestPrereleaseManifest(): String? = runCatching {
        val body = get("https://api.github.com/repos/$repo/releases?per_page=10")
        json.parseToJsonElement(body).jsonArray.asSequence()
            .map { it.jsonObject }
            .filter { it["draft"]?.jsonPrimitive?.content != "true" }
            .firstNotNullOfOrNull { rel ->
                rel["assets"]?.jsonArray?.map { it.jsonObject }
                    ?.firstOrNull { it["name"]?.jsonPrimitive?.content == "update.json" }
                    ?.get("browser_download_url")?.jsonPrimitive?.content
            }
    }.getOrNull()

    fun download(asset: ApkAsset, versionCode: Int): Flow<DownloadProgress> = flow {
        dir.mkdirs()
        dir.listFiles()?.filter { !it.name.endsWith("-$versionCode.apk") }?.forEach { it.delete() }
        val target = File(dir, "myBox-$versionCode.apk")
        if (target.isFile && sha256(target).equals(asset.sha256, ignoreCase = true)) {
            emit(DownloadProgress.Done(target)); return@flow
        }
        val part = File(dir, target.name + ".part")
        okHttp.newCall(Request.Builder().url(asset.url).build()).execute().use { resp ->
            if (!resp.isSuccessful) error("下载失败（HTTP ${resp.code}）")
            val total = resp.body.contentLength().takeIf { it > 0 } ?: asset.size
            var read = 0L
            var lastEmit = 0L
            resp.body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (read - lastEmit > 256 * 1024) { lastEmit = read; emit(DownloadProgress.Running(read, total)) }
                    }
                }
            }
        }
        val actual = sha256(part)
        if (!actual.equals(asset.sha256, ignoreCase = true)) {
            part.delete()
            error("安装包校验失败：SHA-256 不一致，已删除下载的文件")
        }
        part.renameTo(target)
        emit(DownloadProgress.Done(target))
    }.flowOn(Dispatchers.IO)

    /** 8.0 起每个应用单独授权「安装未知应用」；7.x 是系统全局的「未知来源」开关，系统安装器会自己提示。 */
    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installIntent(apk: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        internal fun pickAsset(m: UpdateManifest, packageName: String, runningAbi: String, supportedAbis: List<String>): ApkAsset? {
            val byAbi = m.packages[packageName].orEmpty()
            return byAbi[runningAbi] ?: supportedAbis.firstNotNullOfOrNull { byAbi[it] } ?: byAbi["universal"] ?: m.apk
        }
    }

    private fun get(url: String): String =
        okHttp.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { resp ->
            if (!resp.isSuccessful) error(if (resp.code == 404) "还没有发布版本" else "检查更新失败（HTTP ${resp.code}）")
            resp.body.string()
        }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
