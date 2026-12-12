package com.github.mytv.box.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector

// ---------------------------------------------------------------------------------------------
// 设置的数据模型（设计稿 S18）：分组，每组是一串「设置项」。同一份设置项列表同时给三种排版用：
// 手机逐级进入、平板列表加详情两栏、电视「分组 / 设置项 / 取值」三级左右展开；设置搜索也搜这份列表。
// 设置项只描述「是什么、现在是多少、改成什么」，怎么画由 SettingsRows.kt / SettingsTv.kt 决定。
// ---------------------------------------------------------------------------------------------

/** 分组（顺序就是设计稿的顺序）。[id] 用在 [com.github.mytv.box.ui.navigation.SettingsRoute.group] 里。 */
enum class SettingsGroup(val id: String, val title: String, val icon: ImageVector, val intro: String) {
    Sources("sources", "源与配置", Icons.Rounded.Hub, "配置地址、直播地址、首页推荐。"),
    Playback("playback", "播放", Icons.Rounded.PlayCircle, "播放内核、解码和画面。站点可以单独指定播放器，优先于这里的设置。"),
    VideoTags("videoTags", "视频标签", Icons.Rounded.Sell, "点出播放控制层时，在画面上显示分辨率、编码、HDR 和声道等标签。"),
    Parse("parse", "解析", Icons.Rounded.TravelExplore, "需要解析的线路先用哪个解析，以及每个解析最近的成功率。"),
    Live("live", "直播", Icons.Rounded.LiveTv, "直播源打开后的默认行为。"),
    Subtitle("subtitle", "字幕与弹幕", Icons.Rounded.Subtitles, "顶部预览随调节实时变化；播放中改的和这里同步。"),
    Network("network", "网络", Icons.Rounded.Lan, "DNS、hosts、代理和请求标识，改完立即生效。"),
    Appearance("appearance", "外观", Icons.Rounded.Palette, "选项本身就是预览，改完整个界面立即换色。"),
    Search("search", "搜索", Icons.AutoMirrored.Rounded.ManageSearch, "搜索结果怎么显示、哪些站点参与。"),
    Library("library", "影视库", Icons.Rounded.VideoLibrary, "影视库的识别规则、TMDB 密钥和刮削来源。"),
    Data("data", "数据", Icons.Rounded.Storage, "观看历史、备份与同步、运行组件、缓存占用。"),
    About("about", "关于与更新", Icons.Rounded.Info, "版本、应用内更新和问题反馈。"),
    ;

    companion object {
        fun of(id: String?): SettingsGroup? = entries.firstOrNull { it.id == id }
    }
}

/** 分组里的一行：小标题或设置项。 */
sealed interface SettingNode {
    val key: String
}

/** 分组内的小标题（「播放器」「画面与操作」「出错时」）。 */
data class SettingSection(override val key: String, val title: String) : SettingNode

/** 设置项。[value] 是右侧（电视中栏）显示的当前值；[keywords] 只给搜索用。 */
sealed interface SettingItem : SettingNode {
    val title: String
    val description: String?
    val value: String?
    val enabled: Boolean
    val keywords: String
}

/** 开关。 */
class ToggleItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    val checked: Boolean,
    override val enabled: Boolean = true,
    override val keywords: String = "",
    val onChange: (Boolean) -> Unit,
) : SettingItem {
    override val value: String get() = if (checked) "开" else "关"
}

/** 一个可选值；[preview] 是选项自带的小预览（色板、比例示意）。 */
class ChoiceOption(val label: String, val description: String? = null, val preview: (@Composable () -> Unit)? = null)

/**
 * 多选一。选项不超过 3 个且都很短时，手机 / 平板上画成连接式按钮组（「系统 IJK Exo」「跟随系统 浅色 深色」），
 * 否则是一行「当前值 ›」，点开列出全部选项。电视上取值列在右栏。
 */
class ChoiceItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    val options: List<ChoiceOption>,
    val selected: Int,
    override val enabled: Boolean = true,
    override val keywords: String = "",
    val style: ChoiceStyle = ChoiceStyle.Auto,
    val onSelect: (Int) -> Unit,
) : SettingItem {
    override val value: String? get() = options.getOrNull(selected)?.label

    /** 连接式按钮组放得下。 */
    val inline: Boolean get() = style == ChoiceStyle.Auto && options.size in 2..3 && options.all { it.label.length <= 8 && it.preview == null }
}

/** 多选一的画法：自动（按钮组或「当前值 ›」）、选项卡片平铺（主题色来源，选项本身就是色板预览）、总是弹出列表。 */
enum class ChoiceStyle { Auto, Cards, Dialog }

/** 只读的说明行（这个版本只有一种内核时的「播放器」）。 */
class InfoItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    override val value: String? = null,
    override val keywords: String = "",
) : SettingItem {
    override val enabled: Boolean get() = true
}

/** 步进：「− 3 行 +」。长按连续调整。 */
class StepperItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    override val value: String,
    val canDecrease: Boolean = true,
    val canIncrease: Boolean = true,
    override val enabled: Boolean = true,
    override val keywords: String = "",
    val onDecrease: () -> Unit,
    val onIncrease: () -> Unit,
) : SettingItem

/** 文字输入（地址、UA）。[validate] 返回出错说明，null 表示可以保存；[emptyLabel] 是值为空时显示的说法。 */
class TextItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    val text: String,
    val placeholder: String = "",
    val emptyLabel: String = "未设置",
    override val enabled: Boolean = true,
    override val keywords: String = "",
    val validate: (String) -> String? = { null },
    val onSubmit: (String) -> Unit,
) : SettingItem {
    override val value: String get() = text.ifBlank { emptyLabel }
}

/** 点了做一件事或进入下一页。 */
class ActionItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    override val value: String? = null,
    val icon: ImageVector? = null,
    /** 右侧画箭头（进入下一页）；否则是按钮式的动作。 */
    val navigates: Boolean = true,
    val destructive: Boolean = false,
    override val enabled: Boolean = true,
    override val keywords: String = "",
    val onClick: () -> Unit,
) : SettingItem

/** 自定义内容（预览图、解析报告、缓存列表）。[title] / [description] 只给搜索和电视中栏用。 */
class CustomItem(
    override val key: String,
    override val title: String,
    override val description: String? = null,
    override val value: String? = null,
    override val keywords: String = "",
    val content: @Composable () -> Unit,
) : SettingItem {
    override val enabled: Boolean get() = true
}

/** 搜索结果：哪一组的哪一项。 */
data class SettingHit(val group: SettingsGroup?, val item: SettingItem, val path: String)

/** 设置搜索：按名称、说明、当前值和关键词搜，忽略大小写和空格。 */
object SettingsSearch {
    fun normalize(text: String): String = text.lowercase().filterNot { it.isWhitespace() }

    fun matches(item: SettingItem, query: String, groupTitle: String = ""): Boolean {
        val q = normalize(query)
        if (q.isEmpty()) return false
        val hay = normalize(listOfNotNull(item.title, item.description, item.value, item.keywords, groupTitle).joinToString(" "))
        if (hay.contains(q)) return true
        // 多个词：每个词都要出现
        val words = query.trim().split(Regex("\\s+")).map(::normalize).filter { it.isNotEmpty() }
        return words.size > 1 && words.all { hay.contains(it) }
    }

    /** 命中排序：标题命中优先，其次标题开头命中。 */
    fun rank(item: SettingItem, query: String): Int {
        val q = normalize(query)
        val t = normalize(item.title)
        return when {
            t == q -> 0
            t.startsWith(q) -> 1
            t.contains(q) -> 2
            else -> 3
        }
    }
}
