package com.github.mytv.box.library.emby

import com.github.mytv.box.library.MediaSettings
import com.github.mytv.box.library.crypto.SecretCipher
import com.github.mytv.box.library.db.EmbyAccountEntity
import com.github.mytv.box.library.db.MediaDatabase
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import com.github.mytv.box.media.emby.ClientIdentity
import com.github.mytv.box.media.emby.EmbyClient
import com.github.mytv.box.media.emby.EmbyConnector
import com.github.mytv.box.media.emby.EmbyServer
import com.github.mytv.box.media.emby.EmbySession
import com.github.mytv.box.media.emby.ServerKind
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import okhttp3.OkHttpClient

/** 一个已登录的账号（界面用；令牌不出这个类）。 */
data class EmbyAccount(
    val id: String,
    val server: EmbyServer,
    val userId: String,
    val userName: String,
    val userImageTag: String?,
    val lastSyncAt: Long,
    val lastError: String?,
) {
    /** 记历史 / 回写进度用的 sourceKey。 */
    val sourceKey: String get() = SOURCE_PREFIX + id

    companion object {
        const val SOURCE_PREFIX = "emby:"
    }
}

/**
 * Emby / Jellyfin 账号（S15）：发现、探测、登录、多服务器多账号、当前账号。
 * 令牌只以密文落盘（[SecretCipher]），解密后的 [EmbyClient] 缓存在内存里。
 */
class EmbyRepository(
    private val db: MediaDatabase,
    private val cipher: SecretCipher,
    private val settings: MediaSettings,
    private val okHttp: OkHttpClient,
    private val appVersion: String,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.emby()
    private val clients = ConcurrentHashMap<String, EmbyClient>()

    /** 本次进程里登录的「不保持登录」账号：重启后设置里的临时名单会跳过它，不会自动进入。 */
    private val sessionOnlyAccount = MutableStateFlow<String?>(null)

    val accounts: Flow<List<EmbyAccount>> = combine(dao.observe(), settings.prefs) { list, _ -> list.map(::toAccount) }

    /**
     * 当前账号：设置里选过的，否则第一个。
     * 没勾「保持登录」的账号只在本次会话里算当前账号，进程重启后跳过它（令牌仍保留，点一下就能重新登录）。
     */
    val current: Flow<EmbyAccount?> = combine(dao.observe(), settings.prefs, sessionOnlyAccount) { list, prefs, session ->
        val available = list.filter { it.id !in prefs.ephemeralAccounts || it.id == session }
        (available.firstOrNull { it.id == prefs.currentAccount } ?: available.firstOrNull())?.let(::toAccount)
    }

    suspend fun identity(): ClientIdentity = ClientIdentity(version = appVersion, deviceId = settings.deviceId(), deviceName = settings.deviceName())

    fun deviceName(): String = settings.deviceName()

    suspend fun connector(): EmbyConnector = EmbyConnector(okHttp, identity())

    suspend fun discover(timeoutMillis: Long = 3000): List<EmbyServer> = connector().discover(timeoutMillis)

    suspend fun probe(address: String): EmbyServer = connector().probe(address)

    /**
     * 登录成功后保存（同一服务器同一用户覆盖旧令牌），并设为当前账号。
     * [keepLogin] 是 S15「保持登录」勾选框：没勾时令牌仍持久化，但只算本次会话的登录态，
     * 重启应用后不会自动进入，需要用户再点一次这个账号。
     */
    suspend fun save(session: EmbySession, keepLogin: Boolean = true): EmbyAccount {
        val server = session.server
        val old = dao.find(server.id, session.userId)
        val id = old?.id ?: accountId(server.id, session.userId)
        val entity = EmbyAccountEntity(
            id = id,
            serverId = server.id,
            serverName = server.name,
            baseUrl = server.baseUrl,
            kind = server.kind.name,
            version = server.version,
            localAddress = server.localAddress,
            userId = session.userId,
            userName = session.userName,
            userImageTag = session.userImageTag,
            deviceId = session.deviceId,
            tokenEnc = cipher.encrypt(session.accessToken),
            addedAt = old?.addedAt ?: now(),
            lastSyncAt = now(),
            sortOrder = old?.sortOrder ?: 0,
        )
        dao.put(entity)
        clients.remove(id)
        settings.setCurrentAccount(id)
        settings.setAccountEphemeral(id, ephemeral = !keepLogin)
        sessionOnlyAccount.value = if (keepLogin) null else id
        return toAccount(entity)
    }

    /** 用户主动点了一个账号：本次会话算登录，但之前没勾「保持登录」的标记保留。 */
    suspend fun select(id: String) {
        settings.setCurrentAccount(id)
        sessionOnlyAccount.value = id
    }

    suspend fun account(id: String): EmbyAccount? = dao.get(id)?.let(::toAccount)

    /** 账号的客户端；令牌解不开（换了设备、清了密钥）时抛 [MediaErrorKind.Unauthorized]，界面让用户重新登录。 */
    suspend fun client(id: String): EmbyClient {
        clients[id]?.let { return it }
        val e = dao.get(id) ?: throw MediaException("这个账号已经删除", MediaErrorKind.NotFound)
        val token = cipher.decryptOrNull(e.tokenEnc)?.takeIf(String::isNotEmpty)
            ?: throw MediaException("登录信息失效，请重新登录", MediaErrorKind.Unauthorized)
        val session = EmbySession(toServer(e), e.userId, e.userName, token, e.deviceId, e.userImageTag)
        val identity = ClientIdentity(version = appVersion, deviceId = e.deviceId, deviceName = settings.deviceName())
        return EmbyClient(session, identity, okHttp).also { clients[id] = it }
    }

    suspend fun markOk(id: String) = dao.markOk(id, now())

    suspend fun markError(id: String, error: Throwable) {
        dao.markError(id, error.message ?: "连接失败")
        if (error is MediaException && error.kind == MediaErrorKind.Unauthorized) clients.remove(id)
    }

    /** 退出登录（服务器上的令牌一并注销，失败也删本地）。 */
    suspend fun remove(id: String) {
        runCatching { client(id).logout() }
        clients.remove(id)
        dao.delete(id)
        settings.setAccountEphemeral(id, ephemeral = false)
        if (sessionOnlyAccount.value == id) sessionOnlyAccount.value = null
        if (settings.current().currentAccount == id) settings.setCurrentAccount(null)
    }

    private fun toServer(e: EmbyAccountEntity) = EmbyServer(
        id = e.serverId,
        name = e.serverName,
        baseUrl = e.baseUrl,
        kind = runCatching { ServerKind.valueOf(e.kind) }.getOrDefault(ServerKind.Jellyfin),
        version = e.version,
        localAddress = e.localAddress,
    )

    private fun toAccount(e: EmbyAccountEntity) = EmbyAccount(e.id, toServer(e), e.userId, e.userName, e.userImageTag, e.lastSyncAt, e.lastError)

    companion object {
        fun accountId(serverId: String, userId: String): String =
            (serverId.ifEmpty { "server" } + "_" + userId).replace(Regex("[^A-Za-z0-9_-]"), "")
    }
}
