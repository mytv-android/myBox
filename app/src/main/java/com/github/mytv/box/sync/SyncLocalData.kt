package com.github.mytv.box.sync

import android.database.Cursor
import com.github.mytv.box.data.HistoryRepository
import com.github.mytv.box.data.PlayerSettingsRepository
import com.github.mytv.box.data.SettingsRepository
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.data.Subscription
import com.github.mytv.box.data.UserLive
import com.github.mytv.box.data.UserLiveSources
import com.github.mytv.box.data.db.AppDatabase
import com.github.mytv.box.data.db.VodCollect
import com.github.mytv.box.data.db.VodRecord
import com.github.mytv.box.library.MediaLibrary
import com.github.mytv.box.library.db.EmbyAccountEntity
import com.github.mytv.box.library.db.LibraryRootEntity
import com.github.mytv.box.library.db.LockableField
import com.github.mytv.box.library.db.RoomLibraryStore
import com.github.mytv.box.library.db.RuleRow
import com.github.mytv.box.library.drive.DriveConfig
import com.github.mytv.box.library.drive.DriveType
import com.github.mytv.box.library.db.DriveEntity
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.scrape.LibraryMovie
import com.github.mytv.box.media.scrape.LibraryShow
import com.github.mytv.box.media.scrape.MatchCandidate
import com.github.mytv.box.media.scrape.TmdbType
import com.github.mytv.box.media.scrape.UnmatchedItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// ---------------------------------------------------------------------------------------------
// 同步记录 ↔ 本机数据（设计稿 S23「同步内容」）。每个分区一种记录：
// - 收藏、观看历史：键 = 站点 key | vod_id（媒体库条目的 sourceKey 本身带前缀，和站点 key 不冲突）；
// - 配置（订阅）、用户直播源：键 = 地址；
// - NAS 位置、Emby / Jellyfin 服务器、影视库文件夹：键 = 本机的 id（各设备保持一致），不带密码和令牌；
// - 刮削选择：手动认过、改过字段的条目（键 = movie:<id> / show:<id>）和忽略的待确认项（ignore:<id>）；
// - 刮削规则：键 = 关键字；
// - 设置：键 = app.<设置键> / player.<设置键>，来自两个设置仓库的 syncable()（已经排除了跟设备有关的键）。
// 应用到本机时尽量走各仓库已有的方法（会顺带清缓存、注销登录）；需要保留 id 的直接写表。
// ---------------------------------------------------------------------------------------------

internal val recordJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

private fun <T> T.toJson(serializer: KSerializer<T>): JsonElement = recordJson.encodeToJsonElement(serializer, this)

private fun <T> JsonElement?.parse(serializer: KSerializer<T>): T? =
    this?.let { runCatching { recordJson.decodeFromJsonElement(serializer, it) }.getOrNull() }

@Serializable
internal data class FavoriteData(
    val sourceKey: String,
    val vodId: String,
    val name: String,
    val pic: String? = null,
    val siteName: String = "",
    val follow: Boolean = false,
)

@Serializable
internal data class HistoryData(
    val sourceKey: String,
    val vodId: String,
    val siteName: String = "",
    val vodName: String,
    val vodPic: String? = null,
    val vodRemarks: String? = null,
    val flag: String = "",
    val episodeIndex: Int = 0,
    val episodeName: String = "",
    val positionMs: Long = 0,
    val durationMs: Long = 0,
)

@Serializable
internal data class NamedData(
    val name: String,
    /** 配置改过地址后带上现在用的地址；老版本没有这个字段，读出来是 null。 */
    val url: String? = null,
)

@Serializable
internal data class DriveData(val type: String, val name: String, val summary: String = "", val config: JsonElement)

@Serializable
internal data class EmbyData(
    val serverId: String,
    val serverName: String,
    val baseUrl: String,
    val kind: String,
    val localAddress: String? = null,
    val userId: String,
    val userName: String,
)

@Serializable
internal data class RootData(
    val driveId: String,
    val path: String,
    val name: String,
    val contentType: String,
    val writeNfo: Boolean = false,
    val autoScan: Boolean = true,
    val useNfo: Boolean = true,
    val useTmdb: Boolean = true,
)

@Serializable
internal data class RuleData(val type: String, val tmdbId: Int, val title: String, val year: Int? = null)

/**
 * 一处手动选择。[files] 是「位置 id|路径」，在别的设备上靠它找到同一批文件；[locked] 里的字段连同值一起带上
 * （手动改过的片名、年份、海报……）。
 */
@Serializable
internal data class ChoiceData(
    val kind: String,
    val id: String,
    val tmdb: Int? = null,
    val files: List<String> = emptyList(),
    val title: String? = null,
    val year: Int? = null,
    val locked: List<String> = emptyList(),
    val originalTitle: String? = null,
    val plot: String? = null,
    val genres: List<String>? = null,
    val rating: Double? = null,
    val poster: String? = null,
    val backdrop: String? = null,
)

/** 本机数据的读写。所有方法都在 IO 线程上跑。 */
class SyncLocalData(
    private val settings: SettingsRepository,
    private val playerSettings: PlayerSettingsRepository,
    private val sources: SourceRepository,
    private val userLives: UserLiveSources,
    private val appDb: AppDatabase,
    private val history: HistoryRepository,
    private val media: MediaLibrary,
    /** 配置地址改动的记录（原地址 → 现地址）存在这里（设计稿 S23）。 */
    private val files: SyncFiles,
    private val now: () -> Long = System::currentTimeMillis,
) {

    // ------------------------------------------------------------------------------------ 读

    suspend fun read(section: SyncSection): Map<String, LocalItem> = withContext(Dispatchers.IO) {
        when (section) {
            SyncSection.Favorites -> appDb.collect().all().associate { c ->
                vodKey(c.sourceKey, c.vodId) to LocalItem(FavoriteData(c.sourceKey, c.vodId, c.name, c.pic, c.siteName, c.follow).toJson(FavoriteData.serializer()), c.updateTime)
            }
            SyncSection.History -> appDb.history().all().associate { r ->
                vodKey(r.sourceKey, r.vodId) to LocalItem(
                    HistoryData(r.sourceKey, r.vodId, r.siteName, r.vodName, r.vodPic, r.vodRemarks, r.flag, r.episodeIndex, r.episodeName, r.positionMs, r.durationMs)
                        .toJson(HistoryData.serializer()),
                    r.updateTime,
                )
            }
            SyncSection.Configs -> readConfigs(sources.subscriptions.first())
            SyncSection.Lives -> userLives.all().associate { it.url to LocalItem(NamedData(it.name).toJson(NamedData.serializer()), it.addedAt.takeIf { t -> t > 0 }) }
            SyncSection.Drives -> readDrives()
            SyncSection.Emby -> media.db.emby().all().associate { e ->
                e.id to LocalItem(EmbyData(e.serverId, e.serverName, e.baseUrl, e.kind, e.localAddress, e.userId, e.userName).toJson(EmbyData.serializer()), e.addedAt)
            }
            SyncSection.Roots -> media.db.roots().all().associate { r ->
                r.id to LocalItem(RootData(r.driveId, r.path, r.name, r.contentType, r.writeNfo, r.autoScan, r.useNfo, r.useTmdb).toJson(RootData.serializer()), r.addedAt)
            }
            SyncSection.ScrapeChoices -> readChoices()
            SyncSection.ScrapeRules -> media.db.library().rules().associate { r ->
                r.keyword to LocalItem(RuleData(r.type, r.tmdbId, r.title, r.year).toJson(RuleData.serializer()), r.createdAt)
            }
            SyncSection.Settings -> buildMap {
                settings.syncable().forEach { (k, v) -> put(APP_PREFIX + k, LocalItem(JsonPrimitive(v))) }
                playerSettings.syncable().forEach { (k, v) -> put(PLAYER_PREFIX + k, LocalItem(JsonPrimitive(v))) }
            }
        }
    }

    /**
     * 配置（订阅）的稳定键（设计稿 S23）：同步以地址为键，但用户「改地址」应该是一次修改，
     * 不是「删掉旧地址再加一个新地址」。这里把上次见过的地址与名称对一下：
     * 旧地址不见了、新地址同名出现，就沿用旧地址作稳定键，并在记录里带上现在用的地址。
     */
    private fun readConfigs(all: List<Subscription>): Map<String, LocalItem> {
        val subs = all.filter { it.url.isNotBlank() }
        val saved = files.configAliases()
        val aliases = saved.aliases.toMutableMap() // 原地址（稳定键）→ 现在用的地址
        val known = saved.known
        val currentUrls = subs.map { it.url }.toSet()
        val usedOld = mutableSetOf<String>()
        val result = LinkedHashMap<String, LocalItem>()

        fun existingKey(url: String): String? = aliases.entries.firstOrNull { it.value == url }?.key

        // 已经映射过的先认领，避免同一轮里把某条的新地址当旧地址
        val pending = mutableListOf<Subscription>()
        for (sub in subs) {
            val key = existingKey(sub.url)
            if (key != null) {
                result[key] = LocalItem(NamedData(sub.name, sub.url.takeIf { it != key }).toJson(NamedData.serializer()))
                usedOld += key
            } else {
                pending += sub
            }
        }
        // 剩下的：找同名、且这次不见了的旧地址
        for (sub in pending) {
            val old = known.entries.firstOrNull { (url, name) ->
                name == sub.name && url !in currentUrls && url !in usedOld && subs.none { it.url == url }
            }?.key
            val key = old?.let { existingKey(it) ?: it } ?: sub.url
            if (old != null) {
                aliases[key] = sub.url
                usedOld += key
            }
            // url 只在改过地址时写进记录：没改的配置保持原样，避免每次同步都算一次修改
            result[key] = LocalItem(NamedData(sub.name, sub.url.takeIf { it != key }).toJson(NamedData.serializer()))
        }
        // 只留仍然指向现有地址的映射；限制条数，别让文件无限长
        aliases.entries.removeIf { it.value !in currentUrls }
        if (aliases.size > MAX_CONFIG_ALIASES) {
            repeat(aliases.size - MAX_CONFIG_ALIASES) { aliases.remove(aliases.keys.first()) }
        }
        files.saveConfigAliases(ConfigAliasState(aliases, subs.associate { it.url to it.name }))
        return result
    }

    /** NAS 与网盘（SMB / WebDAV / AList）。本机文件夹、手机存储跟设备有关，不同步。配置去掉密码和令牌。 */
    private suspend fun readDrives(): Map<String, LocalItem> {
        val out = LinkedHashMap<String, LocalItem>()
        for (e in media.db.drives().observe().first()) {
            val type = runCatching { DriveType.valueOf(e.type) }.getOrNull() ?: continue
            if (type != DriveType.Smb && type != DriveType.WebDav && type != DriveType.AList) continue
            val config = media.cipher.decryptOrNull(e.configEnc)?.let { runCatching { DriveConfig.decode(it) }.getOrNull() } ?: continue
            out[e.id] = LocalItem(DriveData(e.type, e.name, e.summary, stripSecrets(config)).toJson(DriveData.serializer()), e.addedAt)
        }
        return out
    }

    private fun readChoices(): Map<String, LocalItem> {
        val out = LinkedHashMap<String, LocalItem>()
        val sql = media.db.openHelper.readableDatabase
        sql.query("SELECT id, locked, data, updatedAt FROM lib_movie WHERE source = 'Manual' OR locked != ''").use { c ->
            while (c.moveToNext()) {
                val movie = runCatching { RoomLibraryStore.decodeMovie(c.string(2)) }.getOrNull() ?: continue
                val data = movieChoice(movie, RoomLibraryStore.parseLocked(c.string(1)))
                out["movie:" + movie.id] = LocalItem(data.toJson(ChoiceData.serializer()))
            }
        }
        sql.query("SELECT id, locked, data, updatedAt FROM lib_show WHERE source = 'Manual' OR locked != ''").use { c ->
            while (c.moveToNext()) {
                val show = runCatching { RoomLibraryStore.decodeShow(c.string(2)) }.getOrNull() ?: continue
                val data = showChoice(show, RoomLibraryStore.parseLocked(c.string(1)))
                out["show:" + show.id] = LocalItem(data.toJson(ChoiceData.serializer()))
            }
        }
        sql.query("SELECT id, data FROM lib_unmatched WHERE ignored = 1").use { c ->
            while (c.moveToNext()) {
                val item = runCatching { RoomLibraryStore.decodeUnmatched(c.string(1)) }.getOrNull() ?: continue
                val data = ChoiceData(kind = KIND_IGNORE, id = item.id, files = item.files.take(MAX_FILES).map { ref(it.ref) }, title = item.parsedTitle)
                out["$KIND_IGNORE:${item.id}"] = LocalItem(data.toJson(ChoiceData.serializer()))
            }
        }
        return out
    }

    private fun Cursor.string(i: Int): String = getString(i).orEmpty()

    /**
     * 历史条数上限挤掉的记录不算删除：本机已经到上限，而且不见的那条比现在最旧的还旧。
     * 其它分区不见了就是删了。
     */
    suspend fun trimmed(section: SyncSection, current: Map<String, LocalItem>): (String, SyncRecord) -> Boolean {
        if (section != SyncSection.History) return { _, _ -> false }
        val limit = historyLimit()
        val oldest = current.values.minOfOrNull { it.at ?: 0L } ?: return { _, _ -> false }
        val full = current.size >= limit
        return { _, record -> full && record.updatedAt <= oldest }
    }

    private suspend fun historyLimit(): Int = settings.current().historyLimit.let { if (it <= 0) SyncDocument.HISTORY_CAP else it }

    // ------------------------------------------------------------------------------------ 写

    /**
     * 把合并结果应用到本机：内容和本机不一样的写进去，合并结果里没了（或是墓碑）而本机还有的删掉。
     * [skip] 是有冲突的键，保持本机原样。单条失败不影响其它条。
     */
    suspend fun apply(section: SyncSection, merged: Map<String, SyncRecord>, current: Map<String, LocalItem>, skip: Set<String>) = withContext(Dispatchers.IO) {
        val upserts = merged.filter { (k, r) -> k !in skip && r.present && current[k]?.data != r.data }
        val deletes = current.filter { (k, _) -> k !in skip && !merged[k].present }
        if (upserts.isEmpty() && deletes.isEmpty()) return@withContext
        when (section) {
            SyncSection.Favorites -> applyFavorites(upserts, deletes)
            SyncSection.History -> applyHistory(merged, upserts, deletes)
            SyncSection.Configs -> applyConfigs(upserts, deletes)
            SyncSection.Lives -> applyLives(upserts, deletes)
            SyncSection.Drives -> applyDrives(upserts, deletes)
            SyncSection.Emby -> applyEmby(upserts, deletes)
            SyncSection.Roots -> applyRoots(upserts, deletes)
            SyncSection.ScrapeChoices -> upserts.forEach { (_, r) -> safely { applyChoice(r.data.parse(ChoiceData.serializer()) ?: return@safely) } }
            SyncSection.ScrapeRules -> applyRules(upserts, deletes)
            SyncSection.Settings -> applySettings(upserts)
        }
    }

    private suspend inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 单条应用失败：下次同步再试，不影响其它条
        }
    }

    private suspend fun applyFavorites(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = appDb.collect()
        for ((_, r) in upserts) safely {
            val d = r.data.parse(FavoriteData.serializer()) ?: return@safely
            val old = dao.get(d.sourceKey, d.vodId)
            if (old == null) {
                dao.insert(VodCollect(sourceKey = d.sourceKey, vodId = d.vodId, updateTime = r.updatedAt, name = d.name, pic = d.pic, siteName = d.siteName, follow = d.follow))
            } else {
                dao.update(old.copy(name = d.name, pic = d.pic, siteName = d.siteName, follow = d.follow, hasUpdate = old.hasUpdate && d.follow))
            }
        }
        for ((_, item) in deletes) safely {
            val d = item.data.parse(FavoriteData.serializer()) ?: return@safely
            dao.delete(d.sourceKey, d.vodId)
        }
    }

    /** 历史：只写进最近的「保留条数」条，免得写进去马上又被挤掉；进度同时写进逐集进度表，播放时从这里续播。 */
    private suspend fun applyHistory(merged: Map<String, SyncRecord>, upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = appDb.history()
        val allowed = merged.entries.filter { it.value.present }.sortedByDescending { it.value.updatedAt }
            .take(historyLimit()).map { it.key }.toSet()
        for ((key, r) in upserts) safely {
            if (key !in allowed) return@safely
            val d = r.data.parse(HistoryData.serializer()) ?: return@safely
            dao.upsert(
                VodRecord(
                    sourceKey = d.sourceKey, vodId = d.vodId, updateTime = r.updatedAt, siteName = d.siteName, vodName = d.vodName,
                    vodPic = d.vodPic, vodRemarks = d.vodRemarks, flag = d.flag, episodeIndex = d.episodeIndex, episodeName = d.episodeName,
                    positionMs = d.positionMs, durationMs = d.durationMs,
                ),
            )
            if (d.positionMs > 0) history.savePosition(d.sourceKey, d.vodId, d.flag, d.episodeIndex, d.positionMs)
        }
        for ((_, item) in deletes) safely {
            val d = item.data.parse(HistoryData.serializer()) ?: return@safely
            dao.get(d.sourceKey, d.vodId)?.let { dao.delete(listOf(it.id)) }
        }
    }

    private suspend fun applyConfigs(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val saved = files.configAliases()
        val aliases = saved.aliases.toMutableMap() // 原地址（稳定键）→ 现在用的地址
        for ((key, item) in deletes) safely {
            val name = item.data.parse(NamedData.serializer())?.name.orEmpty()
            // 删除的是稳定键：真正要删的是它当前指向的地址
            val currentUrl = aliases[key] ?: key
            sources.removeSubscription(Subscription(name, currentUrl))
            if (currentUrl != key) sources.removeSubscription(Subscription(name, key))
            aliases.remove(key)
        }
        val list = sources.subscriptions.first().toMutableList()
        for ((key, r) in upserts.entries.sortedBy { it.value.updatedAt }) {
            val named = r.data.parse(NamedData.serializer()) ?: continue
            // 新版本的记录带着现在用的地址；老版本的记录退回稳定键（本机有映射时用映射后的地址）
            val url = named.url?.takeIf { it.isNotBlank() } ?: aliases[key] ?: key
            if (url != key) {
                aliases[key] = url
                // 别的设备把它当「改地址」：本机上还留着原地址的那条要换掉，不能留成两条
                list.removeAll { it.url == key }
            } else {
                aliases.remove(key)
            }
            val i = list.indexOfFirst { it.url == url }
            if (i >= 0) list[i] = Subscription(named.name, url) else list += Subscription(named.name, url)
        }
        sources.reorder(list)
        files.saveConfigAliases(saved.copy(aliases = aliases))
    }

    private suspend fun applyLives(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val list = userLives.all().filterNot { it.url in deletes.keys }.toMutableList()
        for ((url, r) in upserts.entries.sortedBy { it.value.updatedAt }) {
            val name = r.data.parse(NamedData.serializer())?.name ?: continue
            val i = list.indexOfFirst { it.url == url }
            if (i >= 0) list[i] = list[i].copy(name = name) else list += UserLive(name, url, r.updatedAt)
        }
        userLives.replaceAll(list)
    }

    private suspend fun applyDrives(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = media.db.drives()
        for ((id, r) in upserts) safely {
            val d = r.data.parse(DriveData.serializer()) ?: return@safely
            val remote = runCatching { DriveConfig.json.decodeFromJsonElement(DriveConfig.serializer(), d.config) }.getOrNull() ?: return@safely
            val old = dao.get(id)
            if (old == null) {
                // 新设备：没有密码，第一次打开这个位置时再输入（设计稿 S23「不上传的东西」）
                dao.put(DriveEntity(id = id, type = d.type, name = d.name, summary = d.summary, configEnc = media.cipher.encrypt(DriveConfig.encode(remote)), addedAt = r.updatedAt.takeIf { it > 0 } ?: now()))
            } else {
                val merged = keepSecrets(remote, media.drives.config(id))
                media.drives.update(id, d.name, d.summary, merged)
            }
        }
        for ((id, _) in deletes) safely { media.drives.remove(id) }
    }

    private suspend fun applyEmby(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = media.db.emby()
        for ((id, r) in upserts) safely {
            val d = r.data.parse(EmbyData.serializer()) ?: return@safely
            val old = dao.get(id)
            if (old == null) {
                // 令牌不同步：账号先出现在列表里，打开时提示「重新登录」（令牌解不开按 Unauthorized 处理）
                dao.put(
                    EmbyAccountEntity(
                        id = id, serverId = d.serverId, serverName = d.serverName, baseUrl = d.baseUrl, kind = d.kind, version = "",
                        localAddress = d.localAddress, userId = d.userId, userName = d.userName, deviceId = media.settings.deviceId(),
                        tokenEnc = "", addedAt = r.updatedAt.takeIf { it > 0 } ?: now(),
                    ),
                )
            } else {
                dao.put(old.copy(serverId = d.serverId, serverName = d.serverName, baseUrl = d.baseUrl, kind = d.kind, localAddress = d.localAddress, userId = d.userId, userName = d.userName))
            }
        }
        for ((id, _) in deletes) safely { media.emby.remove(id) }
    }

    private suspend fun applyRoots(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = media.db.roots()
        for ((id, r) in upserts) safely {
            val d = r.data.parse(RootData.serializer()) ?: return@safely
            val old = dao.get(id)
            dao.put(
                LibraryRootEntity(
                    id = id, driveId = d.driveId, path = d.path, name = d.name, contentType = d.contentType, writeNfo = d.writeNfo,
                    autoScan = d.autoScan, useNfo = d.useNfo, useTmdb = d.useTmdb, addedAt = old?.addedAt ?: r.updatedAt.takeIf { it > 0 } ?: now(),
                    lastScanAt = old?.lastScanAt ?: 0, lastScanSummary = old?.lastScanSummary,
                ),
            )
        }
        for ((id, _) in deletes) safely { media.library.removeRoot(id, removeItems = false) }
    }

    private suspend fun applyRules(upserts: Map<String, SyncRecord>, deletes: Map<String, LocalItem>) {
        val dao = media.db.library()
        for ((keyword, r) in upserts) safely {
            val d = r.data.parse(RuleData.serializer()) ?: return@safely
            dao.putRule(RuleRow(keyword, d.type, d.tmdbId, d.title, d.year, r.updatedAt.takeIf { it > 0 } ?: now()))
        }
        for ((keyword, _) in deletes) safely { dao.deleteRule(keyword) }
    }

    private suspend fun applySettings(upserts: Map<String, SyncRecord>) {
        val app = HashMap<String, String>()
        val player = HashMap<String, String>()
        for ((key, r) in upserts) {
            val value = (r.data as? JsonPrimitive)?.contentOrNull ?: continue
            when {
                key.startsWith(APP_PREFIX) -> app[key.removePrefix(APP_PREFIX)] = value
                key.startsWith(PLAYER_PREFIX) -> player[key.removePrefix(PLAYER_PREFIX)] = value
            }
        }
        if (app.isNotEmpty()) settings.applySyncable(app)
        if (player.isNotEmpty()) playerSettings.applySyncable(player)
    }

    /** 冲突处理时把一条记录直接写进本机（[record] 为 null 或墓碑 = 删除）。 */
    suspend fun applyOne(section: SyncSection, key: String, record: SyncRecord?) {
        val current = read(section)
        apply(section, if (record != null) mapOf(key to record) else emptyMap(), current.filterKeys { it == key }, emptySet())
    }

    // ------------------------------------------------------------------------------------ 刮削选择

    private fun movieChoice(m: LibraryMovie, locked: Set<LockableField>): ChoiceData = ChoiceData(
        kind = KIND_MOVIE, id = m.id, tmdb = m.ids.tmdb, files = m.files.take(MAX_FILES).map { ref(it.ref) },
        title = m.title, year = m.year, locked = locked.sortedBy { it.ordinal }.map { it.name },
        originalTitle = m.originalTitle.takeIf { LockableField.OriginalTitle in locked },
        plot = m.plot.takeIf { LockableField.Plot in locked },
        genres = m.genres.takeIf { LockableField.Genres in locked },
        rating = m.rating.takeIf { LockableField.Rating in locked },
        poster = artwork(m.artwork.posterUrl, m.artwork.posterFile).takeIf { LockableField.Poster in locked },
        backdrop = artwork(m.artwork.backdropUrl, m.artwork.backdropFile).takeIf { LockableField.Backdrop in locked },
    )

    private fun showChoice(s: LibraryShow, locked: Set<LockableField>): ChoiceData = ChoiceData(
        kind = KIND_SHOW, id = s.id, tmdb = s.ids.tmdb,
        files = s.seasons.asSequence().flatMap { it.episodes }.flatMap { it.files }.take(MAX_FILES).map { ref(it.ref) }.toList(),
        title = s.title, year = s.year, locked = locked.sortedBy { it.ordinal }.map { it.name },
        originalTitle = s.originalTitle.takeIf { LockableField.OriginalTitle in locked },
        plot = s.plot.takeIf { LockableField.Plot in locked },
        genres = s.genres.takeIf { LockableField.Genres in locked },
        rating = s.rating.takeIf { LockableField.Rating in locked },
        poster = artwork(s.artwork.posterUrl, s.artwork.posterFile).takeIf { LockableField.Poster in locked },
        backdrop = artwork(s.artwork.backdropUrl, s.artwork.backdropFile).takeIf { LockableField.Backdrop in locked },
    )

    /**
     * 在这台设备上重现一处手动选择：同一个条目已经有了就把锁定的字段对齐；还没有就找到同一批文件
     * （待确认里的，或者被认成了别的），按 TMDB 编号重新认（需要这台设备也设了 TMDB 密钥），手动填的片名直接建。
     * 文件还没刮削到的先跳过，下次同步再试。
     */
    private suspend fun applyChoice(d: ChoiceData) {
        val store = media.store
        val library = media.library
        if (d.kind == KIND_IGNORE) {
            val row = media.db.library().unmatched(d.id) ?: return
            if (!row.ignored) store.setIgnored(d.id, true)
            return
        }
        val exists = if (d.kind == KIND_MOVIE) store.movie(d.id) != null else store.show(d.id) != null
        if (!exists) {
            val item = findItem(d) ?: return
            when {
                d.tmdb != null && library.hasTmdb() -> {
                    val type = if (d.kind == KIND_SHOW) TmdbType.Tv else TmdbType.Movie
                    library.resolve(item, MatchCandidate(tmdbId = d.tmdb, type = type, title = d.title.orEmpty(), year = d.year))
                }
                d.id.startsWith("manual-") && !d.title.isNullOrBlank() -> library.resolveManually(item, d.title, d.year, asShow = d.kind == KIND_SHOW)
                else -> return
            }
        }
        applyLocked(d)
    }

    /** 同一批文件在这台设备上属于哪一项。 */
    private suspend fun findItem(d: ChoiceData): UnmatchedItem? {
        val dao = media.db.library()
        val refs = d.files.mapNotNull(::parseRef)
        for ((sourceId, group) in refs.groupBy { it.sourceId }) {
            val owners = dao.filesAt(sourceId, group.map { it.path })
            val unmatched = owners.firstOrNull { it.ownerKind == "unmatched" }
            if (unmatched != null) return media.store.unmatched(unmatched.ownerId)
            val other = owners.firstOrNull { it.ownerId != d.id && (it.ownerKind == KIND_MOVIE || it.ownerKind == KIND_SHOW) }
            if (other != null) return media.library.fixItem(other.ownerKind, other.ownerId)
        }
        return null
    }

    private suspend fun applyLocked(d: ChoiceData) {
        val store = media.store
        val locked = RoomLibraryStore.parseLocked(d.locked.joinToString(","))
        if (d.kind == KIND_MOVIE) {
            val m = store.movie(d.id) ?: return
            var n = m
            if (LockableField.Title in locked && d.title != null) n = n.copy(title = d.title, sortTitle = null)
            if (LockableField.OriginalTitle in locked) n = n.copy(originalTitle = d.originalTitle)
            if (LockableField.Year in locked) n = n.copy(year = d.year)
            if (LockableField.Plot in locked) n = n.copy(plot = d.plot)
            if (LockableField.Genres in locked && d.genres != null) n = n.copy(genres = d.genres)
            if (LockableField.Rating in locked) n = n.copy(rating = d.rating)
            if (LockableField.Poster in locked) n = n.copy(artwork = n.artwork.copy(posterUrl = artworkUrl(d.poster), posterFile = artworkFile(d.poster)))
            if (LockableField.Backdrop in locked) n = n.copy(artwork = n.artwork.copy(backdropUrl = artworkUrl(d.backdrop), backdropFile = artworkFile(d.backdrop)))
            if (n != m || store.lockedFields(KIND_MOVIE, d.id) != locked) store.replaceMovie(n, locked)
        } else {
            val s = store.show(d.id) ?: return
            var n = s
            if (LockableField.Title in locked && d.title != null) n = n.copy(title = d.title, sortTitle = null)
            if (LockableField.OriginalTitle in locked) n = n.copy(originalTitle = d.originalTitle)
            if (LockableField.Year in locked) n = n.copy(year = d.year)
            if (LockableField.Plot in locked) n = n.copy(plot = d.plot)
            if (LockableField.Genres in locked && d.genres != null) n = n.copy(genres = d.genres)
            if (LockableField.Rating in locked) n = n.copy(rating = d.rating)
            if (LockableField.Poster in locked) n = n.copy(artwork = n.artwork.copy(posterUrl = artworkUrl(d.poster), posterFile = artworkFile(d.poster)))
            if (LockableField.Backdrop in locked) n = n.copy(artwork = n.artwork.copy(backdropUrl = artworkUrl(d.backdrop), backdropFile = artworkFile(d.backdrop)))
            if (n != s || store.lockedFields(KIND_SHOW, d.id) != locked) store.replaceShow(n, locked)
        }
    }

    // ------------------------------------------------------------------------------------ 给人看的

    /** 冲突卡片上的名字。 */
    fun title(section: SyncSection, key: String, record: SyncRecord?): String {
        val data = record?.data
        return when (section) {
            SyncSection.Configs, SyncSection.Lives -> data.parse(NamedData.serializer())?.name?.takeIf(String::isNotBlank) ?: key
            SyncSection.Drives -> data.parse(DriveData.serializer())?.name ?: key
            SyncSection.Emby -> data.parse(EmbyData.serializer())?.let { "${it.serverName} · ${it.userName}" } ?: key
            SyncSection.Roots -> data.parse(RootData.serializer())?.name ?: key
            SyncSection.Settings -> settingLabel(key)
            SyncSection.Favorites -> data.parse(FavoriteData.serializer())?.name ?: key
            SyncSection.History -> data.parse(HistoryData.serializer())?.vodName ?: key
            SyncSection.ScrapeChoices -> data.parse(ChoiceData.serializer())?.title ?: key
            SyncSection.ScrapeRules -> key
        }
    }

    companion object {
        const val APP_PREFIX = "app."
        const val PLAYER_PREFIX = "player."
        private const val KIND_MOVIE = RoomLibraryStore.KIND_MOVIE
        private const val KIND_SHOW = RoomLibraryStore.KIND_SHOW
        private const val KIND_IGNORE = "ignore"
        private const val MAX_FILES = 10
        /** 配置「原地址 → 现地址」最多记这么多条。 */
        private const val MAX_CONFIG_ALIASES = 100

        /** 收藏 / 历史的键：站点 key 里的 `|` 转义，保证拆得开。 */
        fun vodKey(sourceKey: String, vodId: String): String = sourceKey.replace("%", "%25").replace("|", "%7C") + "|" + vodId

        private fun ref(r: MediaFileRef): String = r.sourceId + "|" + r.path

        private fun parseRef(s: String): MediaFileRef? {
            val i = s.indexOf('|')
            if (i <= 0) return null
            return MediaFileRef(s.substring(0, i), s.substring(i + 1))
        }

        private fun artwork(url: String?, file: MediaFileRef?): String? = file?.let { "file:" + ref(it) } ?: url

        private fun artworkUrl(v: String?): String? = v?.takeUnless { it.startsWith("file:") }

        private fun artworkFile(v: String?): MediaFileRef? = v?.takeIf { it.startsWith("file:") }?.let { parseRef(it.removePrefix("file:")) }

        /** 配置去掉密码和登录令牌：这些只存在本机的加密存储里。 */
        fun stripSecrets(config: DriveConfig): JsonElement {
            val clean = when (config) {
                is DriveConfig.Smb -> config.copy(password = "")
                is DriveConfig.WebDav -> config.copy(password = "")
                is DriveConfig.AList -> config.copy(password = "", token = "")
                else -> config
            }
            val element = DriveConfig.json.encodeToJsonElement(DriveConfig.serializer(), clean)
            return (element as? JsonObject)?.let { o -> JsonObject(o.filterKeys { it != "password" && it != "token" }) } ?: element
        }

        /** 别的设备改了位置：用户名没变就保留本机的密码。 */
        fun keepSecrets(remote: DriveConfig, local: DriveConfig?): DriveConfig = when {
            remote is DriveConfig.Smb && local is DriveConfig.Smb && local.username == remote.username -> remote.copy(password = local.password)
            remote is DriveConfig.WebDav && local is DriveConfig.WebDav && local.username == remote.username -> remote.copy(password = local.password)
            remote is DriveConfig.AList && local is DriveConfig.AList && local.username == remote.username -> remote.copy(password = local.password, token = local.token)
            else -> remote
        }

        private val SETTING_LABELS = mapOf(
            "theme_mode" to "深浅色", "color_source" to "主题色来源", "palette" to "配色风格", "pure_black" to "纯黑背景",
            "home_wallpaper" to "首页背景图", "home_channels" to "首页频道", "reduce_motion" to "减少动效", "home_rec" to "首页推荐", "DEFAULT_LOAD_LIVE" to "启动时进入直播",
            "history_num" to "历史保留条数", "update_channel" to "更新渠道", "doh_name" to "安全 DNS", "doh_url" to "安全 DNS 地址",
            "use_hosts" to "使用配置里的 hosts", "proxy_mode" to "代理", "user_agent" to "默认 User-Agent",
            "play_speed" to "默认倍速", "play_long_press_speed" to "长按倍速", "play_time_step" to "快进步长", "play_scale" to "画面比例",
            "play_auto_next" to "自动播放下一集", "play_auto_skip" to "跳过片头片尾", "player_progress_bar" to "播放时显示进度条",
            "player_background_listen" to "后台听",
            "auto_change_source" to "播放失败自动换源",
            "parse_default" to "默认解析", "subtitle_text_size" to "字幕大小", "subtitle_time_delay" to "字幕延迟", "danmu_open" to "弹幕",
            "danmu_max_line" to "弹幕行数", "danmu_speed" to "弹幕速度", "danmu_alpha" to "弹幕透明度", "danmu_size_scale" to "弹幕字号",
            "danmu_random_color" to "弹幕随机颜色", "danmu_area" to "弹幕区域", "danmu_api" to "弹幕接口", "live_channel_reverse" to "换台方向",
            "live_cross_group" to "跨分组换台", "live_connect_timeout" to "直播超时", "live_show_net_speed" to "显示网速",
            "live_show_time" to "显示时间", "epg_url" to "节目单地址",
        )

        fun settingLabel(key: String): String {
            val k = key.removePrefix(APP_PREFIX).removePrefix(PLAYER_PREFIX)
            return SETTING_LABELS[k] ?: k
        }

        /** 冲突卡片上一边做了什么：「删除了这个配置」「改成了「深色」」。[key] 是稳定键，用来认出配置改了地址。 */
        fun describe(section: SyncSection, record: SyncRecord?, key: String? = null): String {
            if (!record.present) return "删除了这个" + noun(section)
            val data = record!!.data
            return when (section) {
                SyncSection.Settings -> "改成了「${(data as? JsonPrimitive)?.contentOrNull.orEmpty().ifEmpty { "空" }}」"
                SyncSection.Configs -> data.parse(NamedData.serializer())?.let { d ->
                    // 设计稿 S23：改地址要写成「改地址」，不能只显示「改名」
                    if (!d.url.isNullOrBlank() && key != null && d.url != key) "把地址改成了「${d.url}」"
                    else "改名为「${d.name}」"
                } ?: "改了这个" + noun(section)
                SyncSection.Lives -> data.parse(NamedData.serializer())?.let { "改名为「${it.name}」" } ?: "改了这个" + noun(section)
                SyncSection.Drives -> data.parse(DriveData.serializer())?.let { "改成了「${it.name}」${it.summary.takeIf(String::isNotBlank)?.let { s -> "，$s" }.orEmpty()}" } ?: "改了这个位置"
                SyncSection.Emby -> data.parse(EmbyData.serializer())?.let { "改了地址 ${it.baseUrl}" } ?: "改了这个服务器"
                SyncSection.Roots -> data.parse(RootData.serializer())?.let { "改成了「${it.name}」${it.path}" } ?: "改了这个文件夹"
                else -> "改了这个" + noun(section)
            }
        }

        fun noun(section: SyncSection): String = when (section) {
            SyncSection.Configs -> "配置"
            SyncSection.Lives -> "直播源"
            SyncSection.Drives -> "位置"
            SyncSection.Emby -> "服务器"
            SyncSection.Roots -> "文件夹"
            SyncSection.Settings -> "设置"
            SyncSection.Favorites -> "收藏"
            SyncSection.History -> "记录"
            SyncSection.ScrapeChoices -> "选择"
            SyncSection.ScrapeRules -> "规则"
        }
    }
}
