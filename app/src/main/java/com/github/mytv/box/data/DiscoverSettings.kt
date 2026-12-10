package com.github.mytv.box.data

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

/** 目录频道的数据形态：豆瓣榜单（可带二级标签）、TMDB 内容区、TMDB 题材扇面里的一张卡。 */
enum class CatalogChannelKind { DoubanBoard, Section, Genre }

/**
 * 一个目录频道（设计稿 S03「目录频道」）：原发现页的榜单、播出日历、题材和高分榜都能单独做成频道。
 * 豆瓣榜单的 [tags] 第一项是默认标签，其余是频道里的二级筛选（「热门 / 最新 / 豆瓣高分…」）；
 * TMDB 频道的 [ref] 是发现页快照里的内容区 id 或题材 id。
 */
data class CatalogChannelDef(
    val id: String,
    val title: String,
    val provider: DiscoverProvider,
    val kind: CatalogChannelKind,
    /** 豆瓣榜单类型：movie / tv。 */
    val type: String = "",
    val tags: List<String> = emptyList(),
    val ref: String = "",
    /** 榜单才有名次：网格前三名画主色排名角标。 */
    val ranked: Boolean = true,
) {
    /** 来源标签（设计稿 `.row-from.cat`）：评分来自哪里就标哪里。 */
    val sourceLabel: String get() = provider.label
}

/**
 * 首页频道条（设计稿 S03）。频道按 id 存成一行一个：
 * - [REC] 推荐，固定第一个，不能删除：站点推荐、继续观看与豆瓣榜单（热门电影 / 热门剧集 / 综艺 / 动漫）都在这一页；
 * - [LIB] 片库，当前站点的全部分类、筛选与片源切换，可以隐藏；
 * - 当前片源的分类频道 `cls:<type_name>` 不再存档，由 [recBoards] 之外的站点分类自动排在推荐后面，随片源变化。
 * 存档里旧的目录频道（`db:*` / `sec:*` / `genre:*`）在 [normalize] 时丢弃。
 */
object HomeChannels {
    const val REC = "rec"
    const val LIB = "lib"
    const val CLASS_PREFIX = "cls:"

    /** 推荐页里的四个豆瓣榜单，顺序就是推荐页上的行序。 */
    val recBoards: List<CatalogChannelDef> = listOf(
        CatalogChannelDef(
            "db:movie", "热门电影", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "movie",
            tags = listOf("热门", "最新", "豆瓣高分", "冷门佳片", "华语", "欧美", "韩国", "日本"),
        ),
        CatalogChannelDef(
            "db:tv", "热门剧集", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv",
            tags = listOf("热门", "国产剧", "美剧", "英剧", "韩剧", "日剧", "港剧"),
        ),
        CatalogChannelDef("db:variety", "综艺", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv", tags = listOf("综艺")),
        // 设计稿：动漫将来接 Bangumi；现在用豆瓣的「日本动画」榜单
        CatalogChannelDef("db:anime", "动漫", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv", tags = listOf("日本动画")),
    )

    /** 频道条上固定排在推荐后面的频道：片库（分类频道由当前片源自动排）。 */
    val defaults: List<String> = listOf(REC, LIB)

    fun catalogDef(id: String): CatalogChannelDef? = recBoards.firstOrNull { it.id == id }

    fun classChannel(typeName: String): String = CLASS_PREFIX + typeName.trim()

    fun isKnown(id: String): Boolean = id == REC || id == LIB

    /** 修正存档：去掉不认识的 id（含旧的目录频道与分类频道）、去重，推荐固定第一个。 */
    fun normalize(ids: List<String>): List<String> =
        listOf(REC) + ids.map(String::trim).filter { it != REC && isKnown(it) }.distinct()

    /** 没保存过 = 默认（推荐、片库）；保存过就按存档（只剩推荐也是用户的选择）。一行一个 id。 */
    fun parse(value: String?): List<String> = if (value == null) defaults else normalize(value.split('\n'))

    fun format(ids: List<String>): String = normalize(ids).joinToString("\n")

    /** 删除频道；推荐不能删。 */
    fun remove(ids: List<String>, id: String): List<String> = normalize(ids).filterNot { it == id && it != REC }

    /** 打开频道；已经在里面时不变。 */
    fun add(ids: List<String>, id: String): List<String> = normalize(normalize(ids) + id)
}
