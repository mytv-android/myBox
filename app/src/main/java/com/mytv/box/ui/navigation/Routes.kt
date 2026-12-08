package com.mytv.box.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** 底栏 / 侧栏的五个一级页面（设计稿 2.2）。 */
@Serializable data object HomeRoute : NavKey
@Serializable data object LiveRoute : NavKey
@Serializable data object SearchRoute : NavKey
@Serializable data object LibraryRoute : NavKey
@Serializable data object MineRoute : NavKey

@Serializable data class DetailRoute(val siteKey: String, val vodId: String, val name: String, val pic: String? = null) : NavKey

/**
 * 播放页。点播带 siteKey，由播放页自己调站点的 play 接口和解析；直播 siteKey 为空，urls 直接可播，
 * 多个地址是同一频道的备用线路。
 */
@Serializable
data class PlayerRoute(
    val title: String,
    val urls: List<String>,
    val siteKey: String? = null,
    val flag: String = "",
    val headers: Map<String, String> = emptyMap(),
) : NavKey

@Serializable data object SourcesRoute : NavKey
@Serializable data object AppearanceRoute : NavKey
@Serializable data object AboutRoute : NavKey
@Serializable data object LicensesRoute : NavKey
@Serializable data class LicenseTextRoute(val title: String, val file: String) : NavKey
