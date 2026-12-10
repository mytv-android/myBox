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
 * - [REC] 推荐，固定第一个，不能删除；[LIB] 片库，当前站点的分类与筛选；
 * - [catalog] 里的目录频道：豆瓣 `db:*`、TMDB 内容区 `sec:*`、TMDB 题材 `genre:*`；
 * - 站点分类频道 `cls:<type_name>`：按分类名跨站点对应，当前站点没有同名分类时暂时隐藏，换回来又出现。
 * 删掉的频道回到频道管理的可添加区，不丢任何数据。
 */
object HomeChannels {
    const val REC = "rec"
    const val LIB = "lib"
    const val CLASS_PREFIX = "cls:"

    val catalog: List<CatalogChannelDef> = listOf(
        CatalogChannelDef(
            "db:movie", "热门电影", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "movie",
            tags = listOf("热门", "最新", "豆瓣高分", "冷门佳片", "华语", "欧美", "韩国", "日本"),
        ),
        CatalogChannelDef(
            "db:tv", "热门剧集", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv",
            tags = listOf("热门", "国产剧", "美剧", "英剧", "韩剧", "日剧", "港剧"),
        ),
        CatalogChannelDef("db:variety", "综艺", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv", tags = listOf("综艺")),
        // 设计稿：动漫频道将来接 Bangumi；现在用豆瓣的「日本动画」榜单
        CatalogChannelDef("db:anime", "动漫", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv", tags = listOf("日本动画")),
        CatalogChannelDef("db:doc", "纪录片", DiscoverProvider.Douban, CatalogChannelKind.DoubanBoard, type = "tv", tags = listOf("纪录片")),
        CatalogChannelDef("sec:airing", "播出日历", DiscoverProvider.Tmdb, CatalogChannelKind.Section, ref = DiscoverSections.Airing.id, ranked = false),
        CatalogChannelDef("sec:top", "高分榜", DiscoverProvider.Tmdb, CatalogChannelKind.Section, ref = DiscoverSections.Top.id),
        CatalogChannelDef("sec:trending", "本周趋势", DiscoverProvider.Tmdb, CatalogChannelKind.Section, ref = DiscoverSections.Trending.id),
        CatalogChannelDef("genre:9648", "悬疑推理", DiscoverProvider.Tmdb, CatalogChannelKind.Genre, ref = "9648", ranked = false),
        CatalogChannelDef("genre:878", "科幻想象", DiscoverProvider.Tmdb, CatalogChannelKind.Genre, ref = "878", ranked = false),
        CatalogChannelDef("genre:16", "动画世界", DiscoverProvider.Tmdb, CatalogChannelKind.Genre, ref = "16", ranked = false),
    )

    /** 默认顺序（设计稿 S03）：推荐、热门电影、热门剧集、综艺、动漫、片库。 */
    val defaults: List<String> = listOf(REC, "db:movie", "db:tv", "db:variety", "db:anime", LIB)

    fun catalogDef(id: String): CatalogChannelDef? = catalog.firstOrNull { it.id == id }

    fun classChannel(typeName: String): String = CLASS_PREFIX + typeName.trim()

    /** `cls:电影` → 「电影」；不是站点分类频道时返回 null。 */
    fun className(id: String): String? = id.takeIf { it.startsWith(CLASS_PREFIX) }?.removePrefix(CLASS_PREFIX)?.takeIf(String::isNotBlank)

    fun isKnown(id: String): Boolean = id == REC || id == LIB || catalogDef(id) != null || className(id) != null

    /** 修正存档：去掉不认识的 id、去重，推荐固定第一个。 */
    fun normalize(ids: List<String>): List<String> =
        listOf(REC) + ids.map(String::trim).filter { it != REC && isKnown(it) }.distinct()

    /** 没保存过 = 默认顺序；保存过就按存档（只剩推荐也是用户的选择）。一行一个 id：分类名里可能有逗号。 */
    fun parse(value: String?): List<String> = if (value == null) defaults else normalize(value.split('\n'))

    fun format(ids: List<String>): String = normalize(ids).joinToString("\n")

    /** 删除频道；推荐不能删。 */
    fun remove(ids: List<String>, id: String): List<String> = normalize(ids).filterNot { it == id && it != REC }

    /** 添加到末尾；已经在里面时不变。 */
    fun add(ids: List<String>, id: String): List<String> = normalize(normalize(ids) + id)

    /** 拖动排序：把 [id] 挪到 [target]；推荐固定第一，别的频道也挪不到它前面。 */
    fun moveTo(ids: List<String>, id: String, target: Int): List<String> {
        val list = normalize(ids).toMutableList()
        val from = list.indexOf(id)
        if (from <= 0) return list
        val to = target.coerceIn(1, list.lastIndex)
        if (to == from) return list
        list.removeAt(from)
        list.add(to, id)
        return list
    }

    /**
     * 频道条上实际显示的频道：关掉目录（S18）或关掉对应来源时目录频道消失，频道条只剩推荐、片库和站点分类频道；
     * 站点分类频道只在当前站点有同名分类时出现。
     */
    fun visible(ids: List<String>, prefs: DiscoverPrefs, classNames: Collection<String>): List<String> =
        normalize(ids).filter { id ->
            when {
                id == REC || id == LIB -> true
                className(id) != null -> className(id) in classNames
                else -> catalogDef(id)?.let { prefs.enabled && it.provider in prefs.providers } == true
            }
        }

    /** 频道管理「目录频道」：还没加、来源开着的目录频道。 */
    fun addableCatalog(ids: List<String>, prefs: DiscoverPrefs): List<CatalogChannelDef> =
        if (!prefs.enabled) emptyList() else catalog.filter { it.id !in ids && it.provider in prefs.providers }

    /** 频道管理「站点的分类」：当前站点还没做成频道的分类名。 */
    fun addableClasses(ids: List<String>, classNames: List<String>): List<String> =
        classNames.map(String::trim).filter { it.isNotEmpty() && classChannel(it) !in ids }.distinct()
}
