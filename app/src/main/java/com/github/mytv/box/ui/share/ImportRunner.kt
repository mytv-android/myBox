package com.github.mytv.box.ui.share

import com.github.mytv.box.AppContainer
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.library.drive.DriveConfig
import com.github.mytv.box.library.drive.DriveType
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.share.DeepLinkTarget
import com.github.mytv.box.share.ImportLinks
import com.github.mytv.box.share.ImportSource
import com.github.mytv.box.ui.library.DriveBrowseRoute
import com.github.mytv.box.ui.library.drive.smbError
import com.github.mytv.box.ui.navigation.ConfluxPackageRoute
import com.github.mytv.box.ui.navigation.ConfluxRoute
import com.github.mytv.box.ui.navigation.HomeRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LiveRoute
import com.github.mytv.box.ui.navigation.NetdiskRoute
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private class ImportFailure(message: String) : Exception(message)

/** 一次导入完成后要做的事：提示文字 + 跳到哪里。 */
data class ImportOutcome(val message: String, val destination: DeepLinkTarget)

/**
 * 把用户确认过的 [ImportSource] 真正写进各个仓库。每一类走的是和界面手动添加完全相同的那套方法：
 * 点播配置 / 直播源 / Conflux 扩展与订阅 / Emby 登录 / WebDAV、AList、SMB / 网盘凭据。
 * 需要联网校验的（Emby、WebDAV、AList、SMB）先连一次，失败就不写入。
 */
object ImportRunner {
    suspend fun run(container: AppContainer, source: ImportSource): ImportOutcome = when (source) {
        is ImportSource.Vod -> {
            val name = source.name ?: ImportLinks.defaultName(source)
            container.sources.addSubscription(name, source.url)
            ImportOutcome("已添加点播配置「$name」并开始加载", DeepLinkTarget.SwitchTo(HomeRoute))
        }

        is ImportSource.Live -> {
            val name = source.name ?: ImportLinks.defaultName(source)
            val position = container.userLives.add(name, source.url)
            container.live.rememberLiveIndex(UserLiveSources.INDEX_BASE + position)
            ImportOutcome("已添加直播源「$name」", DeepLinkTarget.SwitchTo(LiveRoute))
        }

        is ImportSource.Conflux -> {
            val record = container.conflux.installFromUrl(source.url)
            val title = record.manifest.title.ifBlank { record.id }
            val version = record.manifest.version.ifBlank { "?" }
            ImportOutcome(
                "已安装 Conflux 扩展包「$title」v$version",
                DeepLinkTarget.Stack(listOf(ConfluxPackageRoute(record.id))),
            )
        }

        is ImportSource.ConfluxSubscription -> {
            val sub = container.conflux.addSubscription(source.url)
            val name = sub.name.ifBlank { ImportLinks.defaultName(source) }
            ImportOutcome("已添加 Conflux 订阅「$name」", DeepLinkTarget.Stack(listOf(ConfluxRoute)))
        }

        is ImportSource.Emby -> {
            val emby = container.media.emby
            val result = attempt("Emby / Jellyfin 登录失败") {
                val connector = emby.connector()
                val server = connector.probe(source.url)
                val session = connector.login(server, source.username, source.password)
                server to emby.save(session, keepLogin = true)
            }
            val (server, account) = result
            ImportOutcome(
                "已登录 ${server.kind.name}「${server.name}」，用户 ${account.userName}",
                DeepLinkTarget.SwitchTo(LibraryRoute),
            )
        }

        is ImportSource.WebDav -> {
            val repo = container.media.drives
            val config = DriveConfig.WebDav(source.url, source.username, source.password)
            val count = attempt("WebDAV 连接失败") { repo.testWebDav(config) }
            val name = source.name ?: ImportLinks.defaultName(source)
            val id = repo.add(
                DriveType.WebDav, name, accountHostSummary(source.url, source.username), config,
                info = "连接成功，根目录有 $count 项",
            )
            ImportOutcome("已添加 WebDAV「$name」（根目录 $count 项）", DeepLinkTarget.Stack(listOf(DriveBrowseRoute(id))))
        }

        is ImportSource.AList -> {
            val repo = container.media.drives
            val config = DriveConfig.AList(source.url, source.path, source.username, source.password, source.token)
            val count = attempt("AList 连接失败") { repo.testAList(config) }
            val name = source.name ?: ImportLinks.defaultName(source)
            val id = repo.add(
                DriveType.AList, name, accountHostSummary(source.url, source.username), config,
                info = "连接成功，根目录有 $count 项",
            )
            ImportOutcome("已添加 AList 网盘「$name」（根目录 $count 项）", DeepLinkTarget.Stack(listOf(DriveBrowseRoute(id))))
        }

        is ImportSource.Smb -> {
            val repo = container.media.drives
            val location = source.location
            val share = location.share.trim()
            val (info, shares) = try {
                repo.connectSmb(location.copy(share = "", path = ""))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ImportFailure("SMB 连接失败：${smbError(e)}")
            }
            if (shares.none { it.name.trim().equals(share, ignoreCase = true) }) {
                throw ImportFailure("这台 SMB 设备上没有共享「$share」，检查共享名后再试")
            }
            val finalLocation = location.copy(share = share)
            val name = source.name ?: finalLocation.share.ifBlank { finalLocation.host }
            val host = finalLocation.host + if (finalLocation.port != com.github.mytv.box.media.smb.SmbLocation.DEFAULT_PORT) ":${finalLocation.port}" else ""
            val who = if (finalLocation.isGuest) "访客" else "用户 ${finalLocation.username}"
            val id = repo.add(
                DriveType.Smb, name, "$host，$who", DriveConfig.Smb.of(finalLocation),
                info = repo.smbInfo(info),
            )
            ImportOutcome("已添加 SMB 共享「$name」", DeepLinkTarget.Stack(listOf(DriveBrowseRoute(id))))
        }

        is ImportSource.Netdisk -> {
            val account = try {
                container.netdisk.save(source.drive, source.credential)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw ImportFailure(e.message ?: "保存${source.drive.title}凭据失败")
            }
            if (!account.loggedIn) throw ImportFailure("${source.drive.title}凭据没有通过校验")
            ImportOutcome("已保存${source.drive.title}凭据", DeepLinkTarget.Stack(listOf(NetdiskRoute)))
        }
    }

    private suspend fun <T> attempt(label: String, block: suspend () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw ImportFailure("$label：${describe(e)}")
    }

    private fun describe(e: Throwable): String = when (e) {
        is MediaException -> when (e.kind) {
            MediaErrorKind.Unauthorized -> "用户名或密码不对"
            MediaErrorKind.Forbidden -> "没有权限"
            MediaErrorKind.NotFound -> "地址或路径不存在"
            MediaErrorKind.Timeout -> "连接超时"
            MediaErrorKind.Network -> e.message ?: "连不上服务器"
            else -> e.message ?: "连接失败"
        }
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun accountHostSummary(url: String, username: String): String {
        val host = authorityOf(url)
        return "$host，" + if (username.isBlank()) "匿名" else "用户 $username"
    }

    private fun authorityOf(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url
        val port = if (parsed.port == HttpUrl.defaultPort(parsed.scheme)) "" else ":${parsed.port}"
        return parsed.host + port
    }
}
