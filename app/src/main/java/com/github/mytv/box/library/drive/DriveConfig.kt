package com.github.mytv.box.library.drive

import com.github.mytv.box.media.smb.SmbLocation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 位置类型（S16 位置列表的类型标签）。 */
enum class DriveType(val label: String) {
    Smb("SMB"),
    WebDav("WebDAV"),
    AList("AList"),
    Saf("本机文件夹"),
    MediaStore("手机存储"),
    /** 配置里 `csp_Local` 带来的本机目录（file:// 直接播放）。 */
    Local("本地"),
}

/** 位置列表的三组（S16「按本机、NAS 与网盘、来自配置分三组」）。 */
enum class DriveGroup { Local, Network, Config }

/** 自己添加的位置的完整配置（含密码）；整份加密后存进 `drive.configEnc`。 */
@Serializable
sealed interface DriveConfig {
    @Serializable
    @SerialName("smb")
    data class Smb(
        val host: String,
        val port: Int = SmbLocation.DEFAULT_PORT,
        val share: String,
        val path: String = "",
        val username: String = "",
        val password: String = "",
        val domain: String = "",
        val guest: Boolean = false,
        val encrypt: Boolean = false,
        /** SMB1 老设备的文件名编码（UTF-8 / GBK / GB18030 / Big5）；SMB2 起忽略。 */
        val encoding: String = "",
        /** 用户确认过的 SMB1 设备。 */
        val smb1: Boolean = false,
    ) : DriveConfig {
        fun location() = SmbLocation(host, port, share, path, username, password, domain, guest, encrypt, encoding, smb1)

        companion object {
            fun of(l: SmbLocation) = Smb(l.host, l.port, l.share, l.path, l.username, l.password, l.domain, l.guest, l.encrypt, l.encoding, l.smb1)
        }
    }

    @Serializable
    @SerialName("webdav")
    data class WebDav(val url: String, val username: String = "", val password: String = "") : DriveConfig

    @Serializable
    @SerialName("alist")
    data class AList(
        val server: String,
        val path: String = "",
        val username: String = "",
        val password: String = "",
        val token: String = "",
        val version: Int = 0,
    ) : DriveConfig

    /** 系统文件选择器授权的文件夹（`ACTION_OPEN_DOCUMENT_TREE`）。 */
    @Serializable
    @SerialName("saf")
    data class Saf(val treeUri: String) : DriveConfig

    /** 手机存储里的全部视频（MediaStore）。 */
    @Serializable
    @SerialName("mediastore")
    data object MediaStore : DriveConfig

    /** 普通文件目录（配置里 `csp_Local` 的路径）。 */
    @Serializable
    @SerialName("local")
    data class Local(val path: String) : DriveConfig

    companion object {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            classDiscriminator = "kind"
        }

        fun encode(config: DriveConfig): String = json.encodeToString(serializer(), config)

        fun decode(text: String): DriveConfig = json.decodeFromString(serializer(), text)
    }
}

/** 位置（界面用）。来自配置的位置只读：在源中心管理，这里不能改。 */
data class Drive(
    val id: String,
    val type: DriveType,
    val name: String,
    /** 不含密码的说明：「192.168.1.10，用户 lin」。 */
    val summary: String,
    val group: DriveGroup,
    /** 来自哪份配置（只有 [DriveGroup.Config]）。 */
    val configName: String? = null,
    val lastOkAt: Long = 0,
    val lastError: String? = null,
    /** 连接信息：「SMB 3.1.1，已加密」。 */
    val info: String? = null,
) {
    val readOnlyEntry: Boolean get() = group == DriveGroup.Config

    /** 记历史 / 进度用的 sourceKey。 */
    val sourceKey: String get() = SOURCE_PREFIX + id

    companion object {
        const val SOURCE_PREFIX = "drive:"
    }
}
