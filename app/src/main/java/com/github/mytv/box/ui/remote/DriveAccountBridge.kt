package com.github.mytv.box.ui.remote

import android.net.Uri
import com.github.mytv.box.library.drive.DriveConfig
import com.github.mytv.box.library.drive.DriveGroup
import com.github.mytv.box.library.drive.DriveRepository
import com.github.mytv.box.library.drive.DriveType
import com.github.mytv.box.ui.library.drive.smbError
import com.github.mytv.box.media.smb.SmbLocation
import com.github.mytv.box.remote.drives.DriveAccount
import com.github.mytv.box.remote.drives.DriveAccountStore
import kotlinx.coroutines.runBlocking

/**
 * 管理网页「存储」页与 [DriveRepository] 之间的桥（S19：用手机改电视上的 SMB / WebDAV 账号）。
 * 本地 HTTP 路由是同步的，这里用 [runBlocking] 复用仓库的挂起接口。
 */
class DriveAccountBridge(private val drives: DriveRepository) : DriveAccountStore {

    override fun list(): List<DriveAccount> = runBlocking {
        drives.all()
            .filter { it.group == DriveGroup.Network && (it.type == DriveType.Smb || it.type == DriveType.WebDav) }
            .mapNotNull { d -> runCatching { drives.config(d.id) }.getOrNull()?.let { accountOf(d.id, d.name, d.summary, it, d.lastOkAt, d.lastError) } }
    }

    override fun save(account: DriveAccount, keepPassword: Boolean): String = runBlocking {
        val password = passwordFor(account, keepPassword)
        when (account.type) {
            "smb" -> {
                val location = smbLocation(account, password)
                val config = DriveConfig.Smb.of(location)
                val name = account.name.ifBlank { location.share.ifBlank { location.host } }
                val who = if (location.isGuest) "访客" else "用户 ${location.username}"
                val summary = hostLabel(location.host, location.port, SmbLocation.DEFAULT_PORT) + "，" + who
                if (account.id.isBlank()) drives.add(DriveType.Smb, name, summary, config)
                else {
                    drives.update(account.id, name, summary, config)
                    account.id
                }
            }
            "webdav" -> {
                val url = normalizeDavUrl(account.url)
                val config = DriveConfig.WebDav(url, account.username, password)
                val name = account.name.ifBlank { Uri.parse(url).authority ?: url }
                val who = if (account.username.isBlank()) "匿名" else "用户 ${account.username}"
                val summary = (Uri.parse(url).authority ?: url) + "，" + who
                if (account.id.isBlank()) drives.add(DriveType.WebDav, name, summary, config)
                else {
                    drives.update(account.id, name, summary, config)
                    account.id
                }
            }
            else -> throw IllegalArgumentException("只支持 SMB 和 WebDAV")
        }
    }

    override fun test(account: DriveAccount, keepPassword: Boolean): String = runBlocking {
        try {
            when (account.type) {
                "smb" -> {
                    val location = smbLocation(account, passwordFor(account, keepPassword))
                    // 不带 share 连一次：既验证账号，又把共享列出来给网页看
                    val (info, shares) = drives.connectSmb(location.copy(share = "", path = ""))
                    val names = shares.take(8).joinToString("、") { it.name }
                    "连接成功（${drives.smbInfo(info)}），找到 ${shares.size} 个共享" + if (names.isNotEmpty()) "：$names" else ""
                }
                "webdav" -> {
                    val count = drives.testWebDav(DriveConfig.WebDav(normalizeDavUrl(account.url), account.username, passwordFor(account, keepPassword)))
                    "连接成功，根目录有 $count 项"
                }
                else -> throw IllegalArgumentException("只支持 SMB 和 WebDAV")
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Exception) {
            throw IllegalArgumentException(smbError(e), e)
        }
    }

    override fun delete(id: String) = runBlocking { drives.remove(id) }

    private suspend fun passwordFor(account: DriveAccount, keepPassword: Boolean): String {
        if (!keepPassword || account.id.isBlank()) return account.password
        return when (val old = drives.config(account.id)) {
            is DriveConfig.Smb -> old.password
            is DriveConfig.WebDav -> old.password
            else -> account.password
        }
    }

    private fun smbLocation(account: DriveAccount, password: String) = SmbLocation(
        host = account.host,
        port = account.port.takeIf { it in 1..65535 } ?: SmbLocation.DEFAULT_PORT,
        share = account.share,
        path = account.path,
        username = account.username,
        password = password,
        domain = account.domain,
        guest = account.guest,
        encrypt = account.encrypt,
        encoding = account.encoding,
        smb1 = account.smb1,
    )

    /** 与电视上的 WebDAV 表单一致：没写协议补 http://，http 没写端口用 5244。 */
    private fun normalizeDavUrl(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return u
        if (!u.contains("://")) u = "http://$u"
        val parsed = runCatching { Uri.parse(u) }.getOrNull()
        if (parsed != null && parsed.port == -1 && parsed.scheme == "http" && !parsed.host.isNullOrBlank()) {
            u = u.replaceFirst(parsed.host!!, parsed.host + ":5244")
        }
        return u
    }

    private fun hostLabel(host: String, port: Int, default: Int) = if (port != default) "$host:$port" else host

    private fun accountOf(id: String, name: String, summary: String, config: DriveConfig, lastOkAt: Long, lastError: String?): DriveAccount? = when (config) {
        is DriveConfig.Smb -> DriveAccount(
            id = id, type = "smb", name = name, summary = summary,
            host = config.host, port = config.port, share = config.share, path = config.path,
            username = config.username, domain = config.domain, guest = config.guest, encrypt = config.encrypt,
            smb1 = config.smb1, encoding = config.encoding,
            hasPassword = config.password.isNotEmpty(), lastOkAt = lastOkAt, lastError = lastError,
        )
        is DriveConfig.WebDav -> DriveAccount(
            id = id, type = "webdav", name = name, summary = summary,
            url = config.url, username = config.username,
            hasPassword = config.password.isNotEmpty(), lastOkAt = lastOkAt, lastError = lastError,
        )
        else -> null
    }
}
