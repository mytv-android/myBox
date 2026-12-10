package com.github.mytv.box.media.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.PipeShare
import com.github.mytv.box.media.MediaErrorKind
import com.github.mytv.box.media.MediaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.EnumSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 一个共享（S16「选择要添加的共享」）。 */
data class SmbShare(
    val name: String,
    val remark: String = "",
    /** 磁盘共享（可浏览）；打印机、IPC 为 false。 */
    val isDisk: Boolean = true,
    /** 管理共享（`C$`、`IPC$` 这类以 `$` 结尾或带 STYPE_SPECIAL 标记的）。 */
    val isSpecial: Boolean = false,
    /** 剩余 / 总空间（字节）；没查或查不到为 null。 */
    val freeSpace: Long? = null,
    val totalSpace: Long? = null,
)

/** 协商结果（S16「位置胶囊」：SMB 3.1.1，已加密）。 */
data class SmbServerInfo(
    /** `SMB 3.1.1` 这样的显示串。 */
    val dialect: String,
    val isSmb3: Boolean,
    /** 会话是否加密传输。 */
    val encrypted: Boolean,
    val signingRequired: Boolean,
    /** 以访客 / 匿名身份登录。 */
    val guest: Boolean,
    val serverName: String?,
    /** 协商到的单次最大读取（字节），流式读取按它分块。 */
    val maxReadSize: Int,
)

/**
 * 一台 SMB 主机的连接（smbj，SMB 2.0.2–3.1.1）。会话按需建立、断线自动重连一次；线程安全。
 * 阻塞方法以 `Blocking` 结尾（本地服务的路由线程用），其余是挂起函数（在 IO 调度器上执行、可取消）。
 *
 * Android 注意：系统 JCE 没有 MD4（NTLM 需要），这里显式使用 Bouncy Castle 的 Provider。
 */
class SmbConnector(
    val location: SmbLocation,
    /** 单次请求超时（秒）。 */
    private val timeoutSeconds: Long = 20,
) : Closeable {

    private val config: SmbConfig = SmbConfig.builder()
        .withSecurityProvider(BCSecurityProvider())
        .withTimeout(timeoutSeconds, TimeUnit.SECONDS)
        // 不设 soTimeout：smbj 的收包线程把读超时当成连接出错并拆掉连接，空闲 30 秒共享就被关掉，
        // 下一次列目录报「DiskShare has already been closed」。单次请求的等待已经由 withTimeout 管着。
        .withEncryptData(location.encrypt)
        // 先发 SMB1 多协议协商：只支持 SMB1 的老设备会回 SMB1 响应，能准确报「仅 SMB1」
        .withMultiProtocolNegotiate(true)
        .build()

    private val client = SMBClient(config)
    private val lock = Any()

    @Volatile
    private var session: Session? = null

    /** 每次重置会话加一；并发的多个读取同时断线时只重置一次。 */
    @Volatile
    private var generation = 0
    private val shares = ConcurrentHashMap<String, DiskShare>()

    /** 建立（或复用）会话。 */
    fun sessionBlocking(): Session {
        session?.takeIf { it.connection.isConnected }?.let { return it }
        synchronized(lock) {
            session?.takeIf { it.connection.isConnected }?.let { return it }
            resetLocked()
            val connection = try {
                client.connect(location.host, location.port)
            } catch (e: Exception) {
                throw e.toSmbException()
            }
            val s = try {
                authenticate(connection)
            } catch (e: Exception) {
                runCatching { connection.close() }
                throw e.toSmbException()
            }
            session = s
            return s
        }
    }

    private fun authenticate(connection: com.hierynomus.smbj.connection.Connection): Session {
        if (!location.isGuest) {
            return connection.authenticate(AuthenticationContext(location.username, location.password.toCharArray(), location.domain.ifBlank { null }))
        }
        // 访客：先按 Guest 账号，失败再匿名（Samba 的 map to guest = bad user 两种都可能）
        return try {
            connection.authenticate(AuthenticationContext.guest())
        } catch (e: SMBApiException) {
            connection.authenticate(AuthenticationContext.anonymous())
        }
    }

    private fun resetLocked() {
        shares.values.forEach { runCatching { it.close() } }
        shares.clear()
        session?.let { s ->
            runCatching { s.close() }
            runCatching { s.connection.close(true) }
        }
        session = null
        generation++
    }

    /** 断开当前会话（下次使用时重连）。 */
    fun reset() = synchronized(lock) { resetLocked() }

    /** 当前会话代号，配合 [resetIf] 使用。 */
    val currentGeneration: Int get() = generation

    /** 只有会话还是 [expected] 那一代时才重置（别的线程已经重连过就不再打断它）。 */
    fun resetIf(expected: Int) = synchronized(lock) { if (generation == expected) resetLocked() }

    override fun close() {
        reset()
        runCatching { client.close() }
    }

    /** 连接并返回协商结果。 */
    suspend fun connect(): SmbServerInfo = io { serverInfoBlocking() }

    fun serverInfoBlocking(): SmbServerInfo {
        val s = sessionBlocking()
        val ctx = s.connection.connectionContext
        val protocol = ctx.negotiatedProtocol
        val dialect = protocol.dialect
        return SmbServerInfo(
            dialect = dialectName(dialect),
            isSmb3 = dialect.isSmb3x,
            encrypted = runCatching { s.shouldEncryptData() }.getOrDefault(false),
            signingRequired = s.isSigningRequired,
            guest = s.isGuest || s.isAnonymous,
            serverName = runCatching { ctx.serverName }.getOrNull(),
            maxReadSize = protocol.maxReadSize,
        )
    }

    /** 协商到的最大读取块，限制在 64 KiB..8 MiB。 */
    val maxReadSize: Int
        get() = runCatching { sessionBlocking().connection.connectionContext.negotiatedProtocol.maxReadSize }
            .getOrDefault(1 shl 20).coerceIn(64 * 1024, 8 shl 20)

    /**
     * 列出共享（走 `IPC$` 上的 srvsvc）。默认只返回磁盘共享、不含 `$` 结尾的管理共享；
     * [includeSpace] = true 时逐个连上去查剩余空间（失败的留空）。
     */
    suspend fun listShares(includeSpace: Boolean = false, includeHidden: Boolean = false): List<SmbShare> = io {
        val raw = withRetry { enumerateShares(sessionBlocking()) }
        raw.map { r ->
            val base = r.type and 0x0FFFFFFFL
            SmbShare(
                name = r.name,
                remark = r.remark,
                isDisk = base == 0L,
                isSpecial = (r.type and 0x80000000L) != 0L || r.name.endsWith("$"),
            )
        }.filter { includeHidden || (it.isDisk && !it.isSpecial) }
            .map { share ->
                if (!includeSpace || !share.isDisk) {
                    share
                } else {
                    val info = runCatching { withShareBlocking(share.name) { it.shareInformation } }.getOrNull()
                    share.copy(freeSpace = info?.freeSpace, totalSpace = info?.totalSpace)
                }
            }
    }

    private fun enumerateShares(session: Session): List<RawShare> {
        val ipc = session.connectShare("IPC$") as? PipeShare ?: throw MediaException("服务器没有 IPC$，无法列出共享", MediaErrorKind.Unsupported)
        try {
            val pipe = ipc.open(
                "srvsvc",
                SMB2ImpersonationLevel.Impersonation,
                EnumSet.of(AccessMask.MAXIMUM_ALLOWED),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN,
                null,
            )
            pipe.use {
                Srvsvc.checkBindAck(it.transact(Srvsvc.bindPdu()))
                val first = it.transact(Srvsvc.requestPdu(Srvsvc.shareEnumStub()))
                val stub = Srvsvc.assembleResponse(first) { buf -> it.read(buf) }
                return Srvsvc.parseShareEnum(stub)
            }
        } finally {
            runCatching { ipc.close() }
        }
    }

    /** 拿到（缓存的）磁盘共享执行 [block]；连接断了重连再试一次。 */
    fun <T> withShareBlocking(name: String, block: (DiskShare) -> T): T = withRetry {
        val share = shares[name]?.takeIf { it.isConnected } ?: run {
            val s = sessionBlocking().connectShare(name) as? DiskShare
                ?: throw MediaException("「$name」不是文件共享", MediaErrorKind.Unsupported)
            shares[name] = s
            s
        }
        block(share)
    }

    suspend fun <T> withShare(name: String, block: (DiskShare) -> T): T = io { withShareBlocking(name, block) }

    /** 执行一次；遇到断线类错误重置会话再试一次，其余错误翻成 [MediaException]。 */
    fun <T> withRetry(block: () -> T): T {
        val gen = generation
        try {
            return block()
        } catch (e: Exception) {
            if (!isConnectionError(e)) throw e.toSmbException()
            resetIf(gen)
        }
        return try {
            block()
        } catch (e: Exception) {
            throw e.toSmbException()
        }
    }

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO) { block() }

    companion object {
        fun dialectName(dialect: SMB2Dialect): String = when (dialect.name) {
            "SMB_2_0_2" -> "SMB 2.0.2"
            "SMB_2_1" -> "SMB 2.1"
            "SMB_3_0" -> "SMB 3.0"
            "SMB_3_0_2" -> "SMB 3.0.2"
            "SMB_3_1_1" -> "SMB 3.1.1"
            else -> dialect.name.replace('_', '.').replaceFirst(".", " ")
        }

        private val RECONNECT_STATUSES = setOf(
            "STATUS_NETWORK_NAME_DELETED", "STATUS_USER_SESSION_DELETED", "STATUS_NETWORK_SESSION_EXPIRED",
            "STATUS_CONNECTION_DISCONNECTED", "STATUS_CONNECTION_RESET", "STATUS_FILE_CLOSED", "STATUS_INVALID_HANDLE",
        )

        /** 是否属于「连接断了、重连能好」的错误。 */
        fun isConnectionError(e: Throwable): Boolean {
            var t: Throwable? = e
            var depth = 0
            while (t != null && depth++ < 8) {
                when (t) {
                    is SMBApiException -> return t.status?.name in RECONNECT_STATUSES
                    is TransportException, is SocketException, is EOFException -> return true
                    // 共享 / 会话已被关掉（连接被拆、服务器回收空闲会话）：重连能好
                    is SMBRuntimeException -> if (t.message?.contains("already been closed", ignoreCase = true) == true) return true
                    is MediaException -> return false
                }
                t = t.cause
            }
            return false
        }
    }
}

/** smbj / 网络异常 → 带「人话」的 [MediaException]（S16「错误提示说人话」）。 */
internal fun Throwable.toSmbException(): MediaException {
    if (this is MediaException) return this
    var t: Throwable? = this
    var depth = 0
    while (t != null && depth++ < 8) {
        when (t) {
            is SMBApiException -> return smbStatusException(t)
            is UnknownHostException -> return MediaException("找不到这台设备（无法解析主机名）", MediaErrorKind.Network, cause = this)
            is ConnectException, is NoRouteToHostException -> return MediaException("设备不在线，或没有开启文件共享（SMB）", MediaErrorKind.Network, cause = this)
            is SocketTimeoutException, is InterruptedIOException -> return MediaException("连接超时", MediaErrorKind.Timeout, cause = this)
        }
        t = t.cause
    }
    val msg = generateSequence(this) { it.cause }.mapNotNull { it.message }.joinToString(" ")
    if (msg.contains("SMB1", ignoreCase = true) || msg.contains("SMBv1", ignoreCase = true) ||
        msg.contains("dialect", ignoreCase = true) || msg.contains("does not support SMB2", ignoreCase = true)
    ) {
        return MediaException("这台设备只支持 SMB1，请到设备后台开启 SMB2 或更高版本", MediaErrorKind.Unsupported, cause = this)
    }
    return when (this) {
        is TransportException, is SMBRuntimeException, is IOException ->
            MediaException("SMB 连接出错" + (message?.takeIf(String::isNotBlank)?.let { "（$it）" } ?: ""), MediaErrorKind.Network, cause = this)
        else -> MediaException("SMB 操作失败" + (message?.takeIf(String::isNotBlank)?.let { "（$it）" } ?: ""), MediaErrorKind.Other, cause = this)
    }
}

private fun smbStatusException(e: SMBApiException): MediaException = when (e.status?.name) {
    "STATUS_LOGON_FAILURE", "STATUS_WRONG_PASSWORD", "STATUS_NO_SUCH_USER" ->
        MediaException("用户名或密码错误", MediaErrorKind.Unauthorized, cause = e)
    "STATUS_ACCOUNT_DISABLED", "STATUS_ACCOUNT_LOCKED_OUT", "STATUS_ACCOUNT_RESTRICTION", "STATUS_PASSWORD_EXPIRED",
    "STATUS_PASSWORD_MUST_CHANGE", "STATUS_INVALID_LOGON_HOURS", "STATUS_INVALID_WORKSTATION" ->
        MediaException("账号不能登录（被禁用、锁定或密码过期）", MediaErrorKind.Unauthorized, cause = e)
    "STATUS_ACCESS_DENIED" -> MediaException("没有这个共享的读取权限", MediaErrorKind.Forbidden, cause = e)
    "STATUS_BAD_NETWORK_NAME" -> MediaException("共享名不存在", MediaErrorKind.NotFound, cause = e)
    "STATUS_OBJECT_NAME_NOT_FOUND", "STATUS_OBJECT_PATH_NOT_FOUND", "STATUS_NO_SUCH_FILE", "STATUS_NOT_FOUND" ->
        MediaException("文件或目录不存在", MediaErrorKind.NotFound, cause = e)
    "STATUS_OBJECT_NAME_COLLISION" -> MediaException("同名文件已存在", MediaErrorKind.Other, cause = e)
    "STATUS_SHARING_VIOLATION" -> MediaException("文件被其它程序占用", MediaErrorKind.Other, cause = e)
    "STATUS_DISK_FULL" -> MediaException("磁盘已满", MediaErrorKind.Other, cause = e)
    "STATUS_MEDIA_WRITE_PROTECTED" -> MediaException("共享是只读的", MediaErrorKind.Forbidden, cause = e)
    "STATUS_NOT_SUPPORTED" -> MediaException("服务器不支持这个操作", MediaErrorKind.Unsupported, cause = e)
    else -> MediaException("SMB 错误：${e.status?.name ?: "0x%08x".format(e.statusCode)}", MediaErrorKind.Server, cause = e)
}
