package com.github.mytv.box.ui.vod

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

// 点播功能内部的子页面路由（只在点播的包里打开，不放进共享的 Routes.kt）。

/** 文件夹的一级（规范 §4.3.5 `vod_tag = folder`）：[typeId] 是传给 category 的 id。 */
@Serializable data class Crumb(val typeId: String, val name: String)

/** 文件夹浏览（设计稿 S06）：[crumbs] 是面包屑，最后一级是当前目录。 */
@Serializable data class FolderRoute(val siteKey: String, val crumbs: List<Crumb>) : NavKey

/** 源中心里一个仓库的详情：站点、解析、直播、原始配置（设计稿 S05）。 */
@Serializable data class ConfigDetailRoute(val url: String, val name: String) : NavKey

/** 原始配置（解密并补全路径后的文本）。 */
@Serializable data class RawConfigRoute(val url: String, val name: String) : NavKey
