package com.github.mytv.box.remote.drives

import com.github.mytv.box.remote.control.LanGate
import com.github.mytv.box.tvbox.LocalRequest
import com.github.mytv.box.tvbox.LocalResponse
import com.github.mytv.box.tvbox.LocalRoute
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 一个自己添加的网络位置（S16 / S19「用手机改电视上的 SMB、WebDAV 账号」）。
 * 列表接口不下发密码，只告诉网页有没有存过；[password] 只在表单提交时带上。
 */
@Serializable
data class DriveAccount(
    val id: String = "",
    /** `smb` / `webdav`。 */
    val type: String,
    val name: String = "",
    val summary: String = "",
    // SMB
    val host: String = "",
    val port: Int = 0,
    val share: String = "",
    val path: String = "",
    val username: String = "",
    val domain: String = "",
    val guest: Boolean = false,
    val encrypt: Boolean = false,
    val smb1: Boolean = false,
    val encoding: String = "",
    // WebDAV
    val url: String = "",
    val hasPassword: Boolean = false,
    val password: String = "",
    val lastOkAt: Long = 0,
    val lastError: String? = null,
)

/** app 侧的存取实现（[DriveRepository] 的适配），路由本身不依赖 app 模块。 */
interface DriveAccountStore {
    fun list(): List<DriveAccount>

    /** 新建（[DriveAccount.id] 为空）或修改；返回位置 id。 */
    fun save(account: DriveAccount, keepPassword: Boolean): String

    /** 实际连一次，返回给人看的成功说明；失败抛异常。 */
    fun test(account: DriveAccount, keepPassword: Boolean): String

    fun delete(id: String)
}

/**
 * 管理网页的「存储」页：列出、添加、修改、删除 SMB / WebDAV 位置。
 *
 * - `GET /drives`：位置列表（不含密码）；
 * - `POST /drive/save`、`/drive/test`、`/drive/delete`：表单参数与 [DriveAccount] 字段同名。
 *
 * 密码留空表示沿用已保存的那个（[DriveAccount.id] 非空时）；勾选 `clearPassword=1` 才清空。
 */
class DriveAccountRoutes(
    private val store: DriveAccountStore,
    private val gate: LanGate,
) {
    private val json = Json { encodeDefaults = true }

    val routes: List<LocalRoute> = listOf(
        route("/drives", "GET") { list() },
        route("/drive/save", "POST") { save(it) },
        route("/drive/test", "POST") { test(it) },
        route("/drive/delete", "POST") { delete(it) },
    )

    private fun route(prefix: String, method: String, handler: (LocalRequest) -> LocalResponse) = object : LocalRoute {
        override val prefix = prefix

        override fun handle(request: LocalRequest): LocalResponse? {
            if (request.path != prefix) return null
            gate.check(request)?.let { return it }
            if (request.method != method) return LocalResponse.text(405, "Method Not Allowed")
            return runCatching { handler(request) }.getOrElse { e ->
                val status = if (e is IllegalArgumentException) 400 else 500
                LocalResponse.text(status, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun list(): LocalResponse {
        // 列表接口永远不下发密码（即使实现方忘了清空）
        val drives = store.list().map { it.copy(password = "") }
        return LocalResponse.text(200, json.encodeToString(DriveList.serializer(), DriveList(drives)), JSON)
    }

    private fun save(request: LocalRequest): LocalResponse {
        val account = accountOf(request.params, requireShare = true)
        val keep = keepPassword(account, request.params)
        val id = store.save(account, keep)
        return LocalResponse.text(200, json.encodeToString(DriveSaved.serializer(), DriveSaved(id = id)), JSON)
    }

    private fun test(request: LocalRequest): LocalResponse {
        val account = accountOf(request.params, requireShare = false)
        val message = store.test(account, keepPassword(account, request.params))
        return LocalResponse.text(200, json.encodeToString(DriveTestResult.serializer(), DriveTestResult(message = message)), JSON)
    }

    private fun delete(request: LocalRequest): LocalResponse {
        val id = request.params["id"]?.trim().orEmpty()
        if (id.isEmpty()) throw IllegalArgumentException("缺少位置 id")
        store.delete(id)
        return LocalResponse.text(200, """{"ok":true}""", JSON)
    }

    private fun keepPassword(account: DriveAccount, params: Map<String, String>) =
        account.id.isNotBlank() && account.password.isEmpty() && params["clearPassword"] != "1"

    private fun accountOf(params: Map<String, String>, requireShare: Boolean): DriveAccount {
        val type = params["type"]?.trim()?.lowercase().orEmpty()
        if (type != "smb" && type != "webdav") throw IllegalArgumentException("只支持 SMB 和 WebDAV")
        val port = params["port"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_SMB_PORT
        val account = DriveAccount(
            id = params["id"]?.trim().orEmpty(),
            type = type,
            name = params["name"]?.trim().orEmpty(),
            host = params["host"]?.trim().orEmpty(),
            port = port,
            share = params["share"]?.trim()?.trim('/')?.trim('\\').orEmpty(),
            path = params["path"]?.trim()?.trim('/')?.trim('\\').orEmpty(),
            username = params["username"]?.trim().orEmpty(),
            domain = params["domain"]?.trim().orEmpty(),
            guest = params["guest"] == "1" || params["guest"] == "true",
            encrypt = params["encrypt"] == "1" || params["encrypt"] == "true",
            smb1 = params["smb1"] == "1" || params["smb1"] == "true",
            encoding = params["encoding"]?.trim().orEmpty(),
            url = params["url"]?.trim().orEmpty(),
            password = params["password"].orEmpty(),
        )
        if (type == "smb") {
            if (account.host.isEmpty()) throw IllegalArgumentException("请填写服务器地址")
            if (requireShare && account.share.isEmpty()) throw IllegalArgumentException("请填写共享名")
        } else {
            if (account.url.isEmpty()) throw IllegalArgumentException("请填写服务器地址")
        }
        return account
    }

    @Serializable
    private data class DriveList(val drives: List<DriveAccount>)

    @Serializable
    private data class DriveSaved(val ok: Boolean = true, val id: String)

    @Serializable
    private data class DriveTestResult(val ok: Boolean = true, val message: String)

    companion object {
        private const val JSON = "application/json; charset=utf-8"
        private const val DEFAULT_SMB_PORT = 445
    }
}
