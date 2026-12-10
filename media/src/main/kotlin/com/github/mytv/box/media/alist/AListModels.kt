package com.github.mytv.box.media.alist

import com.github.mytv.box.media.internal.MediaJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/** `csp_AList` 的 `drives[].login`（§4.7）。 */
@Serializable
data class AListLogin(val username: String = "", val password: String = "")

/** 目录密码 `drives[].params[]`：`{path, pass}`。 */
@Serializable
data class AListPathPassword(val path: String = "/", val pass: String = "")

/**
 * 一个 AList 网盘（`csp_AList` ext 的 `drives[]` 一项，字段名与 §4.7 一致，可直接从配置反序列化）。
 */
@Serializable
data class AListDrive(
    /** 显示名（也是 `type_id`）。 */
    val name: String = "",
    /** 站点根，可含路径：`https://alist.example.com/阿里分享` → 主机 + 起始目录 `/阿里分享`。 */
    val server: String = "",
    /** 2 旧版 / 3 新版；0 自动探测。 */
    val version: Int = 0,
    /** 起始目录（优先于 [server] 里的路径）。 */
    val path: String = "",
    /** 已登录 token。 */
    val token: String = "",
    val search: Boolean = true,
    val hidden: Boolean = false,
    val login: AListLogin? = null,
    val params: List<AListPathPassword> = emptyList(),
)

/** `csp_AList` 的 ext：`[Drive]` 或 `{vodPic, drives:[Drive]}`。 */
data class AListExt(val vodPic: String? = null, val drives: List<AListDrive>)

object AListConfig {
    /** 解析 ext（JSON 文本）；格式不对返回空列表。 */
    fun parseExt(ext: String): AListExt {
        val element = runCatching { MediaJson.parseToJsonElement(ext.trim()) }.getOrNull() ?: return AListExt(drives = emptyList())
        return parseExt(element)
    }

    fun parseExt(element: JsonElement): AListExt = when (element) {
        is JsonArray -> AListExt(drives = element.mapNotNull { runCatching { MediaJson.decodeFromJsonElement<AListDrive>(it) }.getOrNull() })
        is JsonObject -> {
            val drives = (element["drives"] as? JsonArray)?.mapNotNull { runCatching { MediaJson.decodeFromJsonElement<AListDrive>(it) }.getOrNull() }.orEmpty()
            val pic = runCatching { element["vodPic"]?.jsonPrimitive?.content }.getOrNull()
            AListExt(pic, drives)
        }
        else -> AListExt(drives = emptyList())
    }
}

// ---------------------------------------------------------------------------------------------- 接口 DTO

@Serializable
internal data class AListEnvelope(
    val code: Int = 0,
    val message: String = "",
    val data: JsonElement? = null,
)

@Serializable
internal data class AListLoginData(val token: String = "")

/** v3 `fs/list` / `fs/get` / `fs/search` 的对象。 */
@Serializable
data class AListObject(
    val name: String = "",
    val size: Long = 0,
    @SerialName("is_dir") val isDir: Boolean = false,
    val modified: String? = null,
    val sign: String? = null,
    val thumb: String? = null,
    val type: Int = 0,
    @SerialName("raw_url") val rawUrl: String? = null,
    val provider: String? = null,
    /** `fs/search` 结果的父目录。 */
    val parent: String? = null,
)

@Serializable
internal data class AListListData(
    val content: List<AListObject>? = null,
    val total: Long = 0,
    val write: Boolean = false,
    val provider: String? = null,
)

@Serializable
internal data class AListSearchData(val content: List<AListObject>? = null, val total: Long = 0)

/** v2 `public/path` 的数据。 */
@Serializable
internal data class AListV2PathData(val type: String = "", val files: List<AListV2File> = emptyList())

@Serializable
internal data class AListV2File(
    val name: String = "",
    val size: Long = 0,
    /** 1 = 目录。 */
    val type: Int = 0,
    @SerialName("updated_at") val updatedAt: String? = null,
    val thumbnail: String? = null,
    val url: String? = null,
)
