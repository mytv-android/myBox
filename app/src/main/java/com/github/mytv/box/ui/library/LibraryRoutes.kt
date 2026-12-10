package com.github.mytv.box.ui.library

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------
// 媒体库内部的子页面路由（只在 ui/library 里用；入口是共享的 LibraryRoute）。
// ---------------------------------------------------------------------------------------------

// ---- S15 Emby / Jellyfin
@Serializable data object EmbyAddServerRoute : NavKey

@Serializable
data class EmbyLoginRoute(
    val baseUrl: String,
    val serverId: String,
    val name: String,
    val kind: String,
    val version: String,
    val localAddress: String? = null,
) : NavKey

/** 一个媒体库视图（或文件夹 / 合集）的海报墙。 */
@Serializable
data class EmbyLibraryRoute(
    val accountId: String,
    val parentId: String?,
    val title: String,
    val collectionType: String? = null,
    /** resume / nextup / favorites：首页各行的「全部」。 */
    val special: String? = null,
) : NavKey

@Serializable data class EmbyItemRoute(val accountId: String, val itemId: String, val title: String) : NavKey
@Serializable data class EmbySearchRoute(val accountId: String) : NavKey
@Serializable data class EmbyLiveRoute(val accountId: String) : NavKey

// ---- S16 NAS、网盘与本地
@Serializable data class DriveBrowseRoute(val driveId: String, val path: String = "/") : NavKey
@Serializable data object DriveAddSmbRoute : NavKey
@Serializable
data class DriveSmbLoginRoute(
    val host: String,
    val port: Int = 445,
    val name: String? = null,
    val share: String = "",
    val path: String = "",
    /** 从「仅 SMB1」的风险说明点「仍然连接」进来；登录页显示文件名编码选择。 */
    val smb1: Boolean = false,
    /** SMB1 文件名编码（UTF-8 / GBK / GB18030 / Big5）。 */
    val encoding: String = "",
) : NavKey

/** WebDAV / AList 表单；[editId] 不为空时是编辑。 */
@Serializable data class DriveFormRoute(val type: String, val editId: String? = null) : NavKey

// ---- S21 刮削与影视库
@Serializable data class LibrarySetupRoute(val driveId: String, val path: String) : NavKey
@Serializable data class LibraryScanRoute(val rootId: String) : NavKey
@Serializable data class LibraryItemRoute(val kind: String, val id: String, val title: String) : NavKey
@Serializable data class LibraryInfoRoute(val kind: String, val id: String) : NavKey
@Serializable data class LibraryMatchRoute(val unmatchedId: String, val queue: Boolean = true) : NavKey
@Serializable data object LibraryUnmatchedRoute : NavKey
@Serializable data object LibrarySettingsRoute : NavKey
@Serializable data class LibraryNfoRoute(val rootId: String) : NavKey

/** 只看某个根目录的海报墙（从文件夹视图切过来）。 */
@Serializable data class LibraryWallRoute(val rootId: String? = null, val title: String = "影视库") : NavKey
