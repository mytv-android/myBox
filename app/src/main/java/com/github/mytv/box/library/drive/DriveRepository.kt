package com.github.mytv.box.library.drive

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.github.mytv.box.data.ConfigState
import com.github.mytv.box.data.SourceRepository
import com.github.mytv.box.library.crypto.SecretCipher
import com.github.mytv.box.library.db.DriveEntity
import com.github.mytv.box.library.db.MediaDatabase
import com.github.mytv.box.library.net.LanProxySelector
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.MediaFileRef
import com.github.mytv.box.media.MediaFileSystem
import com.github.mytv.box.media.MediaPaths
import com.github.mytv.box.media.Playable
import com.github.mytv.box.media.alist.AListClient
import com.github.mytv.box.media.alist.AListConfig
import com.github.mytv.box.media.alist.AListDrive
import com.github.mytv.box.media.alist.AListFileSystem
import com.github.mytv.box.media.alist.AListLogin
import com.github.mytv.box.media.smb.Smb1Connector
import com.github.mytv.box.media.smb.Smb1FileSystem
import com.github.mytv.box.media.smb.SmbConnector
import com.github.mytv.box.media.smb.SmbFileSystem
import com.github.mytv.box.media.smb.SmbLocation
import com.github.mytv.box.media.smb.SmbServerInfo
import com.github.mytv.box.media.smb.SmbShare
import com.github.mytv.box.media.smb.SmbStreamRoute
import com.github.mytv.box.media.stream.HttpRelayRoute
import com.github.mytv.box.media.webdav.WebDavClient
import com.github.mytv.box.media.webdav.WebDavConfig
import com.github.mytv.box.media.webdav.WebDavFileSystem
import com.github.mytv.box.tvbox.Site
import java.io.Closeable
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** 来自配置的位置（csp_AList / csp_Samba），连同建文件系统要的参数。 */
private sealed interface ConfigDrive {
    val drive: Drive

    data class AList(override val drive: Drive, val source: AListDrive) : ConfigDrive
    data class Smb(override val drive: Drive, val location: SmbLocation) : ConfigDrive
    data class Local(override val drive: Drive, val root: String) : ConfigDrive
}

/**
 * S16 的位置：自己添加的 SMB / WebDAV / AList / 本机文件夹 / 手机存储（存 media.db，配置加密），
 * 加上当前配置里的 csp_AList、csp_Samba 站点（跟着配置走，只读）。负责建文件系统、测试连接、起播。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DriveRepository(
    private val context: Context,
    private val db: MediaDatabase,
    private val cipher: SecretCipher,
    private val okHttp: OkHttpClient,
    sources: SourceRepository,
    private val smbStream: SmbStreamRoute,
    private val httpRelay: HttpRelayRoute,
    private val localStream: LocalStreamRoute,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.drives()
    private val fsCache = ConcurrentHashMap<String, MediaFileSystem>()

    private val configDrives: StateFlow<List<ConfigDrive>> = combine(sources.state, sources.subscriptions) { state, subs -> state to subs }
        .mapLatest { (state, subs) ->
            val ready = state as? ConfigState.Ready ?: return@mapLatest emptyList()
            val configName = subs.firstOrNull { it.url == ready.url }?.name ?: Uri.parse(ready.url).host ?: "当前配置"
            ready.config.sites.flatMap { site -> runCatching { parseSite(site, configName) }.getOrDefault(emptyList()) }
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** 全部位置：本机、NAS 与网盘、来自配置。 */
    val drives: Flow<List<Drive>> = combine(dao.observe(), configDrives) { user, config ->
        user.map(::toDrive) + config.map { it.drive }
    }

    suspend fun all(): List<Drive> = drives.first()

    suspend fun drive(id: String): Drive? = all().firstOrNull { it.id == id }

    /** 自己添加的位置的配置（编辑表单用；含明文密码，只在内存里）。 */
    suspend fun config(id: String): DriveConfig? = dao.get(id)?.let { decodeConfig(it) }

    private fun decodeConfig(e: DriveEntity): DriveConfig? = cipher.decryptOrNull(e.configEnc)?.let { runCatching { DriveConfig.decode(it) }.getOrNull() }

    // ------------------------------------------------------------------------------------ 文件系统

    suspend fun fileSystem(id: String): MediaFileSystem {
        fsCache[id]?.let { return it }
        val fs = withContext(Dispatchers.IO) { createFileSystem(id) }
        return fsCache.putIfAbsent(id, fs) ?: fs
    }

    private suspend fun createFileSystem(id: String): MediaFileSystem {
        configDrives.value.firstOrNull { it.drive.id == id }?.let { cd ->
            return when (cd) {
                is ConfigDrive.AList -> AListFileSystem(id, cd.drive.name, AListClient(cd.source, okHttp), okHttp)
                is ConfigDrive.Smb ->
                    if (cd.location.smb1) Smb1FileSystem(id, cd.drive.name, Smb1Connector(cd.location), smbStream)
                    else SmbFileSystem(id, cd.drive.name, SmbConnector(cd.location), smbStream)
                is ConfigDrive.Local -> LocalFileSystem(id, cd.drive.name, File(cd.root), localStream)
            }
        }
        val entity = dao.get(id) ?: throw MediaException("这个位置已经删除", MediaErrorKind.NotFound)
        val config = decodeConfig(entity) ?: throw MediaException("位置的账号信息解不开，请删除后重新添加", MediaErrorKind.Unauthorized)
        return build(id, entity.name, config)
    }

    private fun build(id: String, name: String, config: DriveConfig): MediaFileSystem = when (config) {
        is DriveConfig.Smb ->
            if (config.smb1) Smb1FileSystem(id, name, Smb1Connector(config.location()), smbStream)
            else SmbFileSystem(id, name, SmbConnector(config.location()), smbStream)
        is DriveConfig.WebDav -> WebDavFileSystem(id, name, WebDavClient(WebDavConfig(config.url, config.username, config.password), okHttp), httpRelay)
        is DriveConfig.AList -> AListFileSystem(id, name, AListClient(alistDrive(name, config), okHttp) { token -> rememberAListToken(id, token) }, okHttp)
        is DriveConfig.Saf -> SafFileSystem(id, name, context, Uri.parse(config.treeUri), localStream)
        DriveConfig.MediaStore -> MediaStoreFileSystem(id, name, context, localStream)
        is DriveConfig.Local -> LocalFileSystem(id, name, File(config.path), localStream)
    }

    private fun alistDrive(name: String, c: DriveConfig.AList) = AListDrive(
        name = name,
        server = c.server,
        version = c.version,
        path = c.path,
        token = c.token,
        login = if (c.username.isNotBlank()) AListLogin(c.username, c.password) else null,
    )

    private fun rememberAListToken(id: String, token: String) {
        // 登录拿到的新 token 落盘（下次启动不用再登录）；在调用线程里同步写不合适，交给 IO
        scope.launch(Dispatchers.IO) {
            runCatching {
                val e = dao.get(id) ?: return@runCatching
                val c = decodeConfig(e) as? DriveConfig.AList ?: return@runCatching
                dao.put(e.copy(configEnc = cipher.encrypt(DriveConfig.encode(c.copy(token = token)))))
            }
        }
    }

    private fun invalidate(id: String) {
        val old = fsCache.remove(id)
        (old as? SmbFileSystem)?.connector?.let { runCatching { it.close() } }
        (old as? Closeable)?.let { runCatching { it.close() } }
    }

    // ------------------------------------------------------------------------------------ 添加 / 修改

    private fun newId() = "d" + UUID.randomUUID().toString().replace("-", "").take(12)

    suspend fun add(type: DriveType, name: String, summary: String, config: DriveConfig, info: String? = null): String {
        val id = newId()
        dao.put(DriveEntity(id = id, type = type.name, name = name, summary = summary, configEnc = cipher.encrypt(DriveConfig.encode(config)), addedAt = now(), lastOkAt = if (info != null) now() else 0, info = info))
        return id
    }

    suspend fun update(id: String, name: String, summary: String, config: DriveConfig) {
        val old = dao.get(id) ?: return
        dao.put(old.copy(name = name, summary = summary, configEnc = cipher.encrypt(DriveConfig.encode(config))))
        invalidate(id)
    }

    suspend fun rename(id: String, name: String) {
        val old = dao.get(id) ?: return
        dao.put(old.copy(name = name))
        invalidate(id)
    }

    suspend fun remove(id: String) {
        val old = dao.get(id) ?: return
        if (old.type == DriveType.Saf.name) {
            (decodeConfig(old) as? DriveConfig.Saf)?.let { c ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(c.treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
        }
        dao.delete(id)
        invalidate(id)
    }

    suspend fun markOk(id: String, info: String? = null) = dao.markOk(id, now(), info)

    suspend fun markError(id: String, error: Throwable) = dao.markError(id, error.message ?: "连接失败")

    // ------------------------------------------------------------------------------------ SMB

    /** 协商 + 登录 + 列共享（S16「登录并选择共享」）。 */
    suspend fun connectSmb(location: SmbLocation): Pair<SmbServerInfo, List<SmbShare>> = withContext(Dispatchers.IO) {
        if (location.smb1) {
            // 用户确认过的 SMB1 老设备：jcifs-ng，445 不通时回落 139（设计稿 S16）
            val connector = Smb1Connector(location.copy(share = "", path = ""))
            try {
                val info = connector.connect()
                info to connector.listShares(includeSpace = true)
            } finally {
                runCatching { connector.close() }
            }
        } else {
            val connector = SmbConnector(location.copy(share = "", path = ""))
            try {
                val info = connector.connect()
                info to connector.listShares(includeSpace = true)
            } finally {
                runCatching { connector.close() }
            }
        }
    }

    /** 每个选中的共享成为一个位置。 */
    suspend fun addSmbShares(location: SmbLocation, shares: List<String>, info: SmbServerInfo?, deviceName: String?): List<String> = shares.map { share ->
        val l = location.copy(share = share, path = "")
        val who = if (l.isGuest) "访客" else "用户 ${l.username}"
        val summary = listOfNotNull(deviceName?.takeIf { it != l.host }, l.host + (if (l.port != SmbLocation.DEFAULT_PORT) ":${l.port}" else ""), who).joinToString("，")
        add(DriveType.Smb, if (shares.size == 1 && deviceName != null) "$deviceName「$share」" else share, summary, DriveConfig.Smb.of(l), info?.let(::smbInfo))
    }

    fun smbInfo(info: SmbServerInfo): String = info.dialect + if (info.encrypted) "，已加密" else ""

    // ------------------------------------------------------------------------------------ WebDAV / AList

    /** 实际列一次根目录，返回项数（S16「连接成功，根目录有 6 项」）。 */
    suspend fun testWebDav(config: DriveConfig.WebDav): Int = withContext(Dispatchers.IO) {
        WebDavClient(WebDavConfig(config.url, config.username, config.password), okHttp).testConnection()
    }

    suspend fun testAList(config: DriveConfig.AList): Int = withContext(Dispatchers.IO) {
        AListClient(alistDrive("test", config), okHttp).list("/").entries.size
    }

    // ------------------------------------------------------------------------------------ 播放与图片

    suspend fun playable(id: String, path: String): Playable = fileSystem(id).playable(path)

    /**
     * 给播放器的地址。播放器用的是应用共用的 OkHttp（跟随系统代理）：局域网地址被 Wi-Fi 代理拦着时
     * （代理到不了家里的 NAS，只会回 502），改走本地转发，由媒体库自己的客户端直连。
     */
    suspend fun playerPlayable(id: String, path: String): Playable {
        val p = playable(id, path)
        if (!LanProxySelector.isProxiedLan(p.url)) return p
        return p.copy(url = relay(p, MediaFileRef(id, path)), headers = emptyMap(), headerlessUrl = null)
    }

    /** 不需要请求头就能打开的地址（图片、字幕、外部播放器）。 */
    suspend fun headerlessUrl(ref: MediaFileRef): String? = runCatching {
        val p = playable(ref.sourceId, ref.path)
        when {
            LanProxySelector.isProxiedLan(p.headerlessUrl ?: p.url) -> relay(p, ref)
            p.headers.isEmpty() -> p.url
            p.headerlessUrl != null -> p.headerlessUrl
            else -> relay(p, ref)
        }
    }.getOrNull()

    private fun relay(p: Playable, ref: MediaFileRef): String =
        httpRelay.urlOf(httpRelay.register(p.url, MediaPaths.name(ref.path), okHttp, p.headers, key = "${ref.sourceId}\u0000${ref.path}"))

    private val imageCache = ConcurrentHashMap<String, String>()

    /** 位置里的图片（poster.jpg）给 Coil 用的地址；结果缓存。 */
    suspend fun imageUrl(ref: MediaFileRef): String? {
        val key = ref.sourceId + "\u0000" + ref.path
        imageCache[key]?.let { return it }
        return headerlessUrl(ref)?.also { imageCache[key] = it }
    }

    // ------------------------------------------------------------------------------------ 配置里的位置

    private suspend fun parseSite(site: Site, configName: String): List<ConfigDrive> {
        val api = site.api.substringAfterLast('.').lowercase()
        return when {
            api == "csp_alist" || api == "csp_alistgo" -> {
                val ext = site.ext ?: return emptyList()
                val parsed = when {
                    ext is JsonPrimitive && ext.isString && ext.content.trim().startsWith("http") -> AListConfig.parseExt(fetchText(ext.content.trim()))
                    ext is JsonPrimitive && ext.isString -> AListConfig.parseExt(ext.content)
                    else -> AListConfig.parseExt(ext)
                }
                parsed.drives.filterNot { it.hidden }.mapIndexed { i, d ->
                    val host = Uri.parse(d.server.let { if (it.contains("://")) it else "http://$it" }).host.orEmpty()
                    ConfigDrive.AList(
                        Drive(id = "cfg-alist-${site.key}-$i", type = DriveType.AList, name = d.name.ifBlank { host }, summary = host, group = DriveGroup.Config, configName = configName),
                        d,
                    )
                }
            }
            api == "csp_local" -> {
                // S16：配置里的本机目录（csp_Local），file:// 直接播放
                val raw = when (val ext = site.ext) {
                    is JsonPrimitive -> ext.content.trim()
                    null -> ""
                    else -> ext.toString()
                }
                val path = runCatching {
                    (kotlinx.serialization.json.Json.parseToJsonElement(raw) as? JsonObject)
                        ?.let { o -> o["path"]?.jsonPrimitive?.contentOrNull ?: o["root"]?.jsonPrimitive?.contentOrNull }
                }.getOrNull() ?: raw.takeIf { it.startsWith("/") }
                val root = path?.takeIf { it.isNotBlank() }
                    ?: android.os.Environment.getExternalStorageDirectory().absolutePath + "/Download"
                listOf(
                    ConfigDrive.Local(
                        Drive(
                            id = "cfg-local-${site.key}", type = DriveType.Local,
                            name = site.name.ifBlank { "本机文件" }, summary = root, group = DriveGroup.Config, configName = configName,
                        ),
                        root,
                    ),
                )
            }
            api == "csp_samba" || api == "csp_smb" -> {
                val ext = site.ext ?: return emptyList()
                val array = when {
                    ext is JsonArray -> ext
                    ext is JsonPrimitive && ext.isString -> runCatching { kotlinx.serialization.json.Json.parseToJsonElement(ext.content) as? JsonArray }.getOrNull()
                    else -> null
                } ?: return emptyList()
                array.mapIndexedNotNull { i, el ->
                    val o = el as? JsonObject ?: return@mapIndexedNotNull null
                    val server = o["server"]?.jsonPrimitive?.contentOrNull ?: return@mapIndexedNotNull null
                    val location = SmbLocation.parse(server) ?: return@mapIndexedNotNull null
                    val name = o["name"]?.jsonPrimitive?.contentOrNull ?: location.share.ifBlank { location.host }
                    ConfigDrive.Smb(
                        Drive(id = "cfg-smb-${site.key}-$i", type = DriveType.Smb, name = name, summary = "${site.name}，${location.displayUrl()}", group = DriveGroup.Config, configName = configName),
                        location,
                    )
                }
            }
            else -> emptyList()
        }
    }

    private fun fetchText(url: String): String = okHttp.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }

    private fun toDrive(e: DriveEntity): Drive {
        val type = runCatching { DriveType.valueOf(e.type) }.getOrDefault(DriveType.Smb)
        val group = if (type == DriveType.Saf || type == DriveType.MediaStore || type == DriveType.Local) DriveGroup.Local else DriveGroup.Network
        return Drive(e.id, type, e.name, e.summary, group, null, e.lastOkAt, e.lastError, e.info)
    }
}
