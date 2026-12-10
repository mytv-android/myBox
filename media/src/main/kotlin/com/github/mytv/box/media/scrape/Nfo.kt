package com.github.mytv.box.media.scrape

import com.github.mytv.box.media.internal.Xml
import com.github.mytv.box.media.internal.XmlElement
import com.github.mytv.box.media.internal.XmlText
import com.github.mytv.box.media.internal.decodeText

/** NFO 的种类（Kodi 约定的根元素名）。 */
enum class NfoKind(val root: String) {
    Movie("movie"),
    TvShow("tvshow"),
    Episode("episodedetails"),
}

data class NfoActor(
    val name: String,
    val role: String? = null,
    val order: Int? = null,
    val thumb: String? = null,
    val tmdbId: Int? = null,
)

data class NfoRating(
    /** `themoviedb` / `imdb` / `tvdb` / `douban`…… */
    val name: String,
    val value: Double,
    val votes: Int? = null,
    val max: Int = 10,
    val isDefault: Boolean = false,
)

/** `<thumb aspect="poster">url</thumb>` 与 `<fanart><thumb>url</thumb></fanart>`。 */
data class NfoArtwork(
    val url: String,
    /** `poster` / `landscape` / `banner` / `clearlogo` / `fanart`……；null = 未注明（Kodi 当海报）。 */
    val aspect: String? = null,
    val season: Int? = null,
)

/** myBox 写 NFO 时留下的记号：哪个文件（大小 + 修改时间）、什么时候、从哪刮的。 */
data class NfoStamp(
    val source: String,
    val scrapedAt: String? = null,
    val fileSize: Long? = null,
    val fileModified: Long? = null,
)

/**
 * 一份 Kodi NFO（movie / tvshow / episodedetails）。读不懂的标签不在这里，写回时由 [Nfo.write] 原样保留。
 * 字段为空 = NFO 里没有这一项。
 */
data class NfoData(
    val kind: NfoKind,
    val title: String? = null,
    val originalTitle: String? = null,
    val sortTitle: String? = null,
    /** episodedetails 里的剧名。 */
    val showTitle: String? = null,
    val year: Int? = null,
    /** `yyyy-MM-dd`。 */
    val premiered: String? = null,
    val aired: String? = null,
    val plot: String? = null,
    val outline: String? = null,
    val tagline: String? = null,
    val runtimeMinutes: Int? = null,
    val mpaa: String? = null,
    val ratings: List<NfoRating> = emptyList(),
    val userRating: Double? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val actors: List<NfoActor> = emptyList(),
    /** `type → id`（`tmdb`、`imdb`、`tvdb`……）。 */
    val uniqueIds: Map<String, String> = emptyMap(),
    val defaultIdType: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val displaySeason: Int? = null,
    val displayEpisode: Int? = null,
    val status: String? = null,
    val setName: String? = null,
    val setOverview: String? = null,
    val thumbs: List<NfoArtwork> = emptyList(),
    val fanart: List<String> = emptyList(),
    /** Jellyfin / Emby 的 `<lockdata>true</lockdata>`：整份锁定，不改写。 */
    val lockData: Boolean = false,
    /** Jellyfin 的 `<lockedfields>Name|Overview</lockedfields>`。 */
    val lockedFields: Set<String> = emptySet(),
    /** NFO 里（或整份就是）的网址：TMDB / IMDb 链接（Kodi「URL NFO」）。 */
    val urls: List<String> = emptyList(),
    val stamp: NfoStamp? = null,
) {
    val tmdbId: Int? get() = uniqueIds["tmdb"]?.toIntOrNull() ?: links.firstOrNull { it.provider == ExternalProvider.Tmdb }?.id?.toIntOrNull()
    val imdbId: String? get() = uniqueIds["imdb"]?.takeIf { it.startsWith("tt") } ?: links.firstOrNull { it.provider == ExternalProvider.Imdb }?.id
    val tvdbId: Int? get() = uniqueIds["tvdb"]?.toIntOrNull() ?: links.firstOrNull { it.provider == ExternalProvider.Tvdb }?.id?.toIntOrNull()

    /** 网址里认出的外部 id。 */
    val links: List<ExternalLink> get() = urls.flatMap(ExternalLinks::parseAll)

    /** 有可用的元数据（不只是一个链接）。 */
    val hasMetadata: Boolean get() = !title.isNullOrBlank()

    /** 有外部 id（可以据此去 TMDB 取资料）。 */
    val hasIds: Boolean get() = tmdbId != null || imdbId != null || tvdbId != null

    val posterUrl: String? get() = thumbs.firstOrNull { it.season == null && (it.aspect == null || it.aspect == "poster") }?.url
    val defaultRating: NfoRating? get() = ratings.firstOrNull { it.isDefault } ?: ratings.firstOrNull()

    fun isLocked(field: NfoField): Boolean = lockData || lockedFields.any { it.equals(field.jellyfinName, ignoreCase = true) }
}

/** 可锁定的字段（Jellyfin `MetadataField` 的名字）。 */
enum class NfoField(val jellyfinName: String) {
    Name("Name"),
    Overview("Overview"),
    Genres("Genres"),
    Studios("Studios"),
    Tags("Tags"),
    Cast("Cast"),
    Runtime("Runtime"),
    OfficialRating("OfficialRating"),
    ProductionLocations("ProductionLocations"),
}

/**
 * Kodi NFO 读写（https://kodi.wiki/view/NFO_files）。
 * - 读：容忍多集 NFO（多个 `<episodedetails>` 根）、XML 后面跟链接、整份只有链接、旧式 `<id>` / `<tmdbid>` / `<rating>`；
 * - 写：已有 NFO 优先——已有的字段一律保留，只补空缺；读不懂的标签原样保留；`lockdata` 为真时不写。
 *   myBox 自己写的 NFO（带 `<mybox>` 记号）允许整份刷新。
 */
object Nfo {

    /** 解析 NFO 字节；多集 NFO 返回多份。解析不了（不是 XML 也没有链接）返回空。 */
    fun read(bytes: ByteArray): List<NfoData> = read(decodeText(bytes))

    fun read(text: String): List<NfoData> {
        val source = text.trim().removePrefix("﻿")
        if (source.isEmpty()) return emptyList()
        val urls = URL.findAll(stripXml(source)).map { it.value.trimEnd('.', ',', ')') }.toList()
        val roots = parseRoots(source)
        if (roots.isEmpty()) {
            if (urls.isEmpty()) return emptyList()
            // 纯链接 NFO：不知道是电影还是剧，按链接里的类型猜
            val kind = if (urls.any { it.contains("/tv/") || it.contains("thetvdb", true) }) NfoKind.TvShow else NfoKind.Movie
            return listOf(NfoData(kind = kind, urls = urls))
        }
        return roots.mapNotNull { root ->
            val kind = NfoKind.entries.firstOrNull { it.root.equals(root.localName, ignoreCase = true) } ?: return@mapNotNull null
            readElement(root, kind, urls)
        }
    }

    /** 写入 / 合并（见类说明）。[existing] 是现有 NFO 的字节；锁定时返回 null。 */
    fun write(data: NfoData, existing: ByteArray? = null): ByteArray? {
        val root = existing?.let { bytes -> runCatching { parseRoots(decodeText(bytes)).firstOrNull() }.getOrNull() }
            ?.takeIf { it.localName.equals(data.kind.root, ignoreCase = true) }
        if (root == null) return Xml.write(build(data, XmlElement(data.kind.root))).toByteArray(Charsets.UTF_8)
        val old = readElement(root, data.kind, emptyList())
        if (old.lockData) return null
        val ours = old.stamp != null
        // 已有 NFO 优先：用旧值盖住新值（myBox 自己写的除外），锁定字段始终用旧值
        val merged = if (ours) keepLocked(data, old) else preferExisting(old, data)
        return Xml.write(build(merged, root)).toByteArray(Charsets.UTF_8)
    }

    // ============================================================================================ 读

    private fun readElement(e: XmlElement, kind: NfoKind, urls: List<String>): NfoData {
        val ids = LinkedHashMap<String, String>()
        var defaultType: String? = null
        for (u in e.childrenNamed("uniqueid")) {
            val type = (u.attr("type") ?: "unknown").lowercase()
            val value = u.text.trim()
            if (value.isEmpty()) continue
            ids.putIfAbsent(type, value)
            if (u.attr("default").equals("true", true)) defaultType = type
        }
        // 旧式 id 标签
        e.childText("tmdbid")?.let { ids.putIfAbsent("tmdb", it) }
        (e.childText("imdbid") ?: e.childText("imdb_id"))?.let { ids.putIfAbsent("imdb", it) }
        e.childText("tvdbid")?.let { ids.putIfAbsent("tvdb", it) }
        e.childText("id")?.let { id ->
            when {
                id.startsWith("tt") -> ids.putIfAbsent("imdb", id)
                id.all(Char::isDigit) -> ids.putIfAbsent(if (kind == NfoKind.Movie) "tmdb" else "tvdb", id)
            }
        }

        val ratings = mutableListOf<NfoRating>()
        e.child("ratings")?.childrenNamed("rating")?.forEach { r ->
            val value = r.childText("value")?.toDoubleOrNull() ?: r.text.trim().toDoubleOrNull() ?: return@forEach
            ratings += NfoRating(
                name = r.attr("name") ?: "default",
                value = value,
                votes = r.childText("votes")?.replace(",", "")?.toIntOrNull(),
                max = r.attr("max")?.toIntOrNull() ?: 10,
                isDefault = r.attr("default").equals("true", true),
            )
        }
        if (ratings.isEmpty()) {
            e.children.filterIsInstance<XmlElement>().firstOrNull { it.localName.equals("rating", true) && it.elements.isEmpty() }?.text?.trim()?.toDoubleOrNull()?.let {
                ratings += NfoRating("default", it, e.childText("votes")?.replace(",", "")?.toIntOrNull(), 10, true)
            }
        }

        val thumbs = e.childrenNamed("thumb").mapNotNull { t ->
            val url = t.text.trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            NfoArtwork(url, t.attr("aspect")?.lowercase(), if (t.attr("type").equals("season", true)) t.attr("season")?.toIntOrNull() else null)
        }
        val fanart = e.child("fanart")?.childrenNamed("thumb")?.mapNotNull { it.text.trim().takeIf(String::isNotEmpty) }.orEmpty()

        val actors = e.childrenNamed("actor").mapNotNull { a ->
            val name = a.childText("name") ?: return@mapNotNull null
            NfoActor(name, a.childText("role"), a.childText("order")?.toIntOrNull(), a.childText("thumb"), a.childText("tmdbid")?.toIntOrNull())
        }

        val set = e.child("set")
        val stamp = e.child("mybox")?.let { m ->
            NfoStamp(
                source = m.childText("source") ?: "unknown",
                scrapedAt = m.childText("scraped"),
                fileSize = m.child("file")?.attr("size")?.toLongOrNull(),
                fileModified = m.child("file")?.attr("modified")?.toLongOrNull(),
            )
        }
        val premiered = e.childText("premiered") ?: e.childText("releasedate") ?: e.childText("aired")?.takeIf { kind != NfoKind.Episode }
        return NfoData(
            kind = kind,
            title = e.childText("title"),
            originalTitle = e.childText("originaltitle"),
            sortTitle = e.childText("sorttitle"),
            showTitle = e.childText("showtitle"),
            year = e.childText("year")?.take(4)?.toIntOrNull() ?: yearOf(premiered) ?: yearOf(e.childText("aired")),
            premiered = premiered,
            aired = e.childText("aired"),
            plot = e.childText("plot"),
            outline = e.childText("outline"),
            tagline = e.childText("tagline"),
            runtimeMinutes = e.childText("runtime")?.filter(Char::isDigit)?.toIntOrNull()?.takeIf { it > 0 },
            mpaa = e.childText("mpaa") ?: e.childText("certification"),
            ratings = ratings,
            userRating = e.childText("userrating")?.toDoubleOrNull()?.takeIf { it > 0 },
            genres = listValues(e, "genre"),
            tags = listValues(e, "tag"),
            studios = listValues(e, "studio"),
            countries = listValues(e, "country"),
            directors = listValues(e, "director"),
            writers = listValues(e, "credits") + listValues(e, "writer"),
            actors = actors,
            uniqueIds = ids,
            defaultIdType = defaultType,
            season = e.childText("season")?.toIntOrNull(),
            episode = e.childText("episode")?.toIntOrNull(),
            displaySeason = e.childText("displayseason")?.toIntOrNull()?.takeIf { it >= 0 },
            displayEpisode = e.childText("displayepisode")?.toIntOrNull()?.takeIf { it >= 0 },
            status = e.childText("status"),
            setName = set?.childText("name") ?: set?.text?.trim()?.takeIf { it.isNotEmpty() && set.elements.isEmpty() },
            setOverview = set?.childText("overview"),
            thumbs = thumbs,
            fanart = fanart,
            lockData = e.childText("lockdata").equals("true", true),
            lockedFields = e.childText("lockedfields")?.split('|')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet().orEmpty(),
            urls = urls,
            stamp = stamp,
        )
    }

    /** 一个标签可能出现多次，也可能是 `动作 / 科幻` 这样用斜杠连起来的。 */
    private fun listValues(e: XmlElement, name: String): List<String> =
        e.childrenNamed(name).flatMap { it.text.split(" / ") }.map(String::trim).filter(String::isNotEmpty).distinct()

    /** 解析出所有根元素；多集 NFO 包一层再解析，XML 后面的链接文本去掉。 */
    private fun parseRoots(text: String): List<XmlElement> {
        val body = text.replace(XML_DECL, "").trim()
        val start = body.indexOf('<')
        val end = body.lastIndexOf('>')
        if (start < 0 || end <= start) return emptyList()
        val xml = body.substring(start, end + 1)
        val wrapper = runCatching { Xml.parse("<nfo-root>$xml</nfo-root>", namespaceAware = false) }.getOrNull() ?: return emptyList()
        return wrapper.elements
    }

    private fun stripXml(text: String): String = text.replace(Regex("""<[^>]*>"""), " ")

    private val XML_DECL = Regex("""<\?xml[^>]*\?>""")
    private val URL = Regex("""https?://[^\s<>"']+""")

    // ============================================================================================ 写

    /** 旧值优先：旧 NFO 有的字段保留，缺的用新值补。 */
    private fun preferExisting(old: NfoData, new: NfoData): NfoData = NfoData(
        kind = new.kind,
        title = old.title ?: new.title,
        originalTitle = old.originalTitle ?: new.originalTitle,
        sortTitle = old.sortTitle ?: new.sortTitle,
        showTitle = old.showTitle ?: new.showTitle,
        year = old.year ?: new.year,
        premiered = old.premiered ?: new.premiered,
        aired = old.aired ?: new.aired,
        plot = old.plot ?: new.plot,
        outline = old.outline ?: new.outline,
        tagline = old.tagline ?: new.tagline,
        runtimeMinutes = old.runtimeMinutes ?: new.runtimeMinutes,
        mpaa = old.mpaa ?: new.mpaa,
        ratings = old.ratings.ifEmpty { new.ratings },
        userRating = old.userRating ?: new.userRating,
        genres = old.genres.ifEmpty { new.genres },
        tags = old.tags.ifEmpty { new.tags },
        studios = old.studios.ifEmpty { new.studios },
        countries = old.countries.ifEmpty { new.countries },
        directors = old.directors.ifEmpty { new.directors },
        writers = old.writers.ifEmpty { new.writers },
        actors = old.actors.ifEmpty { new.actors },
        uniqueIds = new.uniqueIds + old.uniqueIds,
        defaultIdType = old.defaultIdType ?: new.defaultIdType,
        season = old.season ?: new.season,
        episode = old.episode ?: new.episode,
        displaySeason = old.displaySeason ?: new.displaySeason,
        displayEpisode = old.displayEpisode ?: new.displayEpisode,
        status = old.status ?: new.status,
        setName = old.setName ?: new.setName,
        setOverview = old.setOverview ?: new.setOverview,
        thumbs = old.thumbs.ifEmpty { new.thumbs },
        fanart = old.fanart.ifEmpty { new.fanart },
        lockData = old.lockData,
        lockedFields = old.lockedFields,
        urls = emptyList(),
        // 旧 NFO 不是 myBox 写的，不加记号，下次也不会被整份刷新
        stamp = null,
    )

    /** myBox 自己的 NFO：整份用新值，只有锁定字段保留旧值。 */
    private fun keepLocked(new: NfoData, old: NfoData): NfoData {
        fun <T> pick(field: NfoField, newValue: T, oldValue: T): T = if (old.isLocked(field)) oldValue else newValue
        return new.copy(
            title = pick(NfoField.Name, new.title, old.title),
            originalTitle = pick(NfoField.Name, new.originalTitle, old.originalTitle),
            sortTitle = pick(NfoField.Name, new.sortTitle, old.sortTitle),
            plot = pick(NfoField.Overview, new.plot, old.plot),
            outline = pick(NfoField.Overview, new.outline, old.outline),
            genres = pick(NfoField.Genres, new.genres, old.genres),
            studios = pick(NfoField.Studios, new.studios, old.studios),
            tags = pick(NfoField.Tags, new.tags, old.tags),
            actors = pick(NfoField.Cast, new.actors, old.actors),
            runtimeMinutes = pick(NfoField.Runtime, new.runtimeMinutes, old.runtimeMinutes),
            mpaa = pick(NfoField.OfficialRating, new.mpaa, old.mpaa),
            countries = pick(NfoField.ProductionLocations, new.countries, old.countries),
            lockData = old.lockData,
            lockedFields = old.lockedFields,
        )
    }

    /**
     * 把 [data] 写进 [root]：已知标签整组替换（放在原来第一次出现的位置，没有就追加），
     * 未知标签（`<fileinfo>`、`<dateadded>`、各种插件的私有标签）不动。
     */
    private fun build(data: NfoData, root: XmlElement): XmlElement {
        fun put(name: String, values: List<XmlElement>) = replace(root, name, values)
        fun el(name: String, text: String?, attrs: Map<String, String> = emptyMap()) = XmlElement(name, attributes = LinkedHashMap(attrs)).also {
            if (text != null) it.children += XmlText(text)
        }
        fun text(name: String, value: Any?) = put(name, listOfNotNull(value?.toString()?.takeIf(String::isNotBlank)?.let { el(name, it) }))
        fun texts(name: String, values: List<String>) = put(name, values.map { el(name, it) })

        text("title", data.title)
        text("originaltitle", data.originalTitle)
        text("sorttitle", data.sortTitle)
        if (data.kind == NfoKind.Episode) text("showtitle", data.showTitle)
        if (data.kind == NfoKind.Episode) {
            text("season", data.season)
            text("episode", data.episode)
            text("displayseason", data.displaySeason)
            text("displayepisode", data.displayEpisode)
        }
        put(
            "ratings",
            if (data.ratings.isEmpty()) emptyList() else listOf(
                XmlElement("ratings").apply {
                    for (r in data.ratings) {
                        val attrs = linkedMapOf("name" to r.name, "max" to r.max.toString())
                        if (r.isDefault) attrs["default"] = "true"
                        val rating = XmlElement("rating", attributes = attrs)
                        rating.addElement("value", trimNumber(r.value))
                        r.votes?.let { rating.addElement("votes", it.toString()) }
                        children += rating
                    }
                },
            ),
        )
        text("userrating", data.userRating?.let(::trimNumber))
        text("plot", data.plot)
        text("outline", data.outline)
        text("tagline", data.tagline)
        text("runtime", data.runtimeMinutes)
        text("mpaa", data.mpaa)
        put(
            "thumb",
            data.thumbs.map { t ->
                val attrs = LinkedHashMap<String, String>()
                t.aspect?.let { attrs["aspect"] = it }
                t.season?.let {
                    attrs["type"] = "season"
                    attrs["season"] = it.toString()
                }
                el("thumb", t.url, attrs)
            },
        )
        put("fanart", if (data.fanart.isEmpty()) emptyList() else listOf(XmlElement("fanart").apply { data.fanart.forEach { addElement("thumb", it) } }))
        // 旧式 id 标签改写成 uniqueid
        if (data.uniqueIds.isNotEmpty()) for (legacy in listOf("tmdbid", "imdbid", "imdb_id", "tvdbid", "id")) root.removeChildren(legacy)
        val defaultType = data.defaultIdType ?: listOf("tmdb", "imdb", "tvdb").firstOrNull { it in data.uniqueIds } ?: data.uniqueIds.keys.firstOrNull()
        put(
            "uniqueid",
            data.uniqueIds.map { (type, value) ->
                val attrs = linkedMapOf("type" to type)
                if (type == defaultType) attrs["default"] = "true"
                el("uniqueid", value, attrs)
            },
        )
        texts("genre", data.genres)
        texts("tag", data.tags)
        texts("country", data.countries)
        if (data.kind != NfoKind.Episode && (data.setName != null)) {
            put("set", listOf(XmlElement("set").apply {
                addElement("name", data.setName)
                data.setOverview?.let { addElement("overview", it) }
            }))
        }
        texts("credits", data.writers)
        root.removeChildren("writer")
        texts("director", data.directors)
        text("premiered", if (data.kind == NfoKind.Episode) null else data.premiered)
        text("year", data.year)
        text("aired", data.aired ?: if (data.kind == NfoKind.Episode) data.premiered else null)
        text("status", data.status)
        texts("studio", data.studios)
        put(
            "actor",
            data.actors.map { a ->
                XmlElement("actor").apply {
                    addElement("name", a.name)
                    a.role?.takeIf(String::isNotBlank)?.let { addElement("role", it) }
                    a.order?.let { addElement("order", it.toString()) }
                    a.thumb?.let { addElement("thumb", it) }
                    a.tmdbId?.let { addElement("tmdbid", it.toString()) }
                }
            },
        )
        if (data.lockData) text("lockdata", "true")
        text("lockedfields", data.lockedFields.takeIf { it.isNotEmpty() }?.joinToString("|"))
        put(
            "mybox",
            data.stamp?.let { s ->
                listOf(
                    XmlElement("mybox").apply {
                        addElement("source", s.source)
                        s.scrapedAt?.let { addElement("scraped", it) }
                        if (s.fileSize != null || s.fileModified != null) {
                            val attrs = LinkedHashMap<String, String>()
                            s.fileSize?.let { attrs["size"] = it.toString() }
                            s.fileModified?.let { attrs["modified"] = it.toString() }
                            addElement("file", attrs = attrs)
                        }
                    },
                )
            }.orEmpty(),
        )
        return root
    }

    private fun replace(root: XmlElement, name: String, values: List<XmlElement>) {
        // 先去掉元素之间的空白文本（写出时统一缩进），再定位，插入位置才准
        root.children.removeAll { it is XmlText && it.text.isBlank() }
        val index = root.children.indexOfFirst { it is XmlElement && it.localName.equals(name, ignoreCase = true) }
        root.removeChildren(name)
        val at = if (index < 0) root.children.size else index
        root.children.addAll(at, values)
    }

    private fun trimNumber(value: Double): String = if (value == Math.floor(value)) value.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, value)
}
