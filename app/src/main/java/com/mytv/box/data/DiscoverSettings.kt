package com.mytv.box.data

/**
 * 发现页（设计稿 S24）的本地设置。目录只是元数据，不新增任何影视源：
 * TMDB 与豆瓣各自可以关闭，关掉的源对应的内容区直接消失，不拿另一个源冒充。
 */
enum class DiscoverProvider(val id: String, val label: String, val description: String) {
    Tmdb("tmdb", "TMDB", "趋势、题材、播出日期与高分榜，需要 S21 里填写的 API Key"),
    Douban("douban", "豆瓣", "电影 / 剧集热榜与评分，公开网页接口，可能随时失效"),
    ;

    companion object {
        fun of(id: String?): DiscoverProvider? = entries.firstOrNull { it.id == id }
    }
}

object DiscoverProviders {
    /** 未保存过 = 两个都开；保存过空串 = 用户把两个都关了。 */
    fun parse(value: String?): Set<DiscoverProvider> {
        if (value == null) return DiscoverProvider.entries.toSet()
        return value.split(',').mapNotNull { DiscoverProvider.of(it.trim()) }.toSet()
    }

    fun format(providers: Set<DiscoverProvider>): String =
        DiscoverProvider.entries.filter { it in providers }.joinToString(",") { it.id }
}

/** 发现页上的一个内容区。[fixedOrder] 的「精选推荐」固定在第一屏，只能隐藏，不能拖动排序。 */
data class DiscoverSectionDef(
    val id: String,
    val title: String,
    val description: String,
    val fixedOrder: Boolean = false,
)

object DiscoverSections {
    val Featured = DiscoverSectionDef("featured", "精选推荐", "固定在第一屏，可隐藏", fixedOrder = true)
    val Airing = DiscoverSectionDef("airing", "追更与播出日历", "本周播出、追剧周历")
    val Douban = DiscoverSectionDef("douban", "豆瓣热榜", "电影、剧集、综艺")
    val Trending = DiscoverSectionDef("trending", "本周趋势", "TMDB 本周趋势，横版卡片")
    val Genres = DiscoverSectionDef("genres", "题材与平台", "海报扇面入口")
    val Top = DiscoverSectionDef("top", "高分榜", "TMDB 高分电影，默认隐藏")

    val all: List<DiscoverSectionDef> = listOf(Featured, Airing, Douban, Trending, Genres, Top)
    val defaultOrder: List<String> = all.map { it.id }
    val defaultHidden: Set<String> = setOf(Top.id)

    fun of(id: String): DiscoverSectionDef? = all.firstOrNull { it.id == id }
}

/** 内容区顺序与显隐；顺序按本机保存，并随 S23 的设置同步。 */
data class DiscoverLayout(
    val order: List<String> = DiscoverSections.defaultOrder,
    val hidden: Set<String> = DiscoverSections.defaultHidden,
) {
    /** 修正旧数据：去掉不认识的 id、补齐新内容区、精选固定第一。 */
    fun normalized(): DiscoverLayout {
        val known = DiscoverSections.all.map { it.id }
        val unique = order.filter { it in known }.distinct()
        val complete = unique + known.filterNot { it in unique }
        val featured = DiscoverSections.Featured.id
        val ordered = if (featured in complete) listOf(featured) + complete.filterNot { it == featured } else complete
        return DiscoverLayout(ordered, hidden.filter { it in known }.toSet())
    }

    val visibleOrder: List<String> get() = normalized().order.filterNot { it in hidden }

    fun isVisible(id: String): Boolean = id !in hidden

    /** 拖动 / 上下移动；精选固定第一，返回原布局。 */
    fun move(id: String, delta: Int): DiscoverLayout {
        val n = normalized()
        if (DiscoverSections.of(id)?.fixedOrder == true) return n
        val from = n.order.indexOf(id)
        if (from < 0) return n
        val to = (from + delta).coerceIn(1.coerceAtMost(n.order.lastIndex), n.order.lastIndex)
        if (to == from) return n
        val list = n.order.toMutableList()
        list.removeAt(from)
        list.add(to, id)
        return n.copy(order = list)
    }

    fun setVisible(id: String, visible: Boolean): DiscoverLayout =
        normalized().let { if (visible) it.copy(hidden = it.hidden - id) else it.copy(hidden = it.hidden + id) }

    companion object {
        fun parse(order: String?, hidden: String?): DiscoverLayout {
            val parsedOrder = order?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            val parsedHidden = hidden?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
            return DiscoverLayout(
                order = parsedOrder?.takeIf { it.isNotEmpty() } ?: DiscoverSections.defaultOrder,
                hidden = parsedHidden ?: DiscoverSections.defaultHidden,
            ).normalized()
        }
    }
}

/** 发现页的完整本地状态。 */
data class DiscoverPrefs(
    val enabled: Boolean = true,
    val providers: Set<DiscoverProvider> = DiscoverProvider.entries.toSet(),
    val layout: DiscoverLayout = DiscoverLayout(),
) {
    val hasProvider: Boolean get() = providers.isNotEmpty()

    fun providerEnabled(p: DiscoverProvider): Boolean = p in providers
}
