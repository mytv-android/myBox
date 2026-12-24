package com.github.mytv.box.netdisk

import android.content.Context
import com.github.mytv.box.library.crypto.SecretCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 一个网盘的登录状态；[accountId] 只用于本机隔离历史与收藏，不含可用凭据。 */
data class NetdiskAccount(
    val drive: NetdiskDrive,
    val loggedIn: Boolean,
    val accountId: String = "",
    val verifiedAt: Long = 0,
)

data class NetdiskState(
    val accounts: Map<String, NetdiskAccount> = emptyMap(),
    val order: List<NetdiskDrive> = NetdiskDrive.ordered,
    val searchOrder: List<NetdiskDrive> = NetdiskDrive.ordered,
    val syncOnSave: Boolean = true,
) {
    fun account(drive: NetdiskDrive): NetdiskAccount = accounts[drive.key] ?: NetdiskAccount(drive, loggedIn = false)

    val loggedIn: List<NetdiskDrive> get() = NetdiskDrive.ordered.filter { account(it).loggedIn }
}

/**
 * 网盘账号库（移植自 MarcoMovie `NetdiskStore`）：凭据用 Android Keystore 的 AES-GCM 加密后存 SharedPreferences，
 * 换设备或清数据后解不开就当作未登录。保存时按需同步到爬虫目录（[NetdiskMirror]）。
 */
class NetdiskStore(
    context: Context,
    private val cipher: SecretCipher,
    private val mirror: NetdiskMirror,
) {
    private val prefs = context.applicationContext.getSharedPreferences("netdisk_accounts", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val _state = MutableStateFlow(read())
    val state: StateFlow<NetdiskState> = _state.asStateFlow()

    /** 解密后的凭据，只给同步与后续网盘线路解析用；不要写日志或界面。 */
    fun credential(drive: NetdiskDrive): String =
        cipher.decryptOrNull(prefs.getString(KEY_CRED + drive.key, null))?.takeIf { NetdiskCredentials.isUsable(drive, it) }.orEmpty()

    /** 校验并保存；不合法抛 [IllegalArgumentException]，消息直接给界面用。 */
    suspend fun save(drive: NetdiskDrive, raw: String): NetdiskAccount = lock.withLock {
        val normalized = NetdiskCredentials.normalize(drive, raw)
        require(normalized.isNotEmpty()) { NetdiskCredentials.invalidMessage(drive) }
        val previous = credential(drive)
        prefs.edit()
            .putString(KEY_CRED + drive.key, cipher.encrypt(normalized))
            .putString(KEY_OWNER + drive.key, NetdiskCredentials.deriveAccountId(drive, normalized))
            .putLong(KEY_AT + drive.key, System.currentTimeMillis())
            .apply()
        _state.value = read()
        if (previous.isNotEmpty() && previous != normalized) mirror.clear(drive, previous)
        if (_state.value.syncOnSave) mirror.write(drive, normalized)
        _state.value.account(drive)
    }

    suspend fun clear(drive: NetdiskDrive) = lock.withLock {
        val previous = credential(drive)
        prefs.edit()
            .remove(KEY_CRED + drive.key)
            .remove(KEY_OWNER + drive.key)
            .remove(KEY_AT + drive.key)
            .apply()
        _state.value = read()
        if (previous.isNotEmpty()) mirror.clear(drive, previous)
    }

    /** 授予存储权限之后，把已登录网盘的凭据补写到共享存储的 `TVBox/` 目录；已有的登录文件不动。 */
    suspend fun fillShared() = lock.withLock {
        if (!_state.value.syncOnSave) return@withLock
        for (drive in _state.value.loggedIn) {
            credential(drive).takeIf { it.isNotEmpty() }?.let { mirror.fillShared(drive, it) }
        }
    }

    /** 「同步到全部源」：把已登录网盘的凭据重新写一遍到爬虫目录；返回同步了几个网盘。 */
    suspend fun syncAll(): Int = lock.withLock {
        var count = 0
        for (drive in _state.value.loggedIn) {
            val cred = credential(drive)
            if (cred.isEmpty()) continue
            mirror.write(drive, cred)
            count++
        }
        count
    }

    fun setSyncOnSave(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SYNC, enabled).apply()
        _state.value = read()
    }

    fun setOrder(drives: List<NetdiskDrive>) {
        val ordered = normalizeOrder(drives)
        prefs.edit().putString(KEY_ORDER, ordered.joinToString(",") { it.key }).apply()
        _state.value = read()
    }

    fun setSearchOrder(drives: List<NetdiskDrive>) {
        val ordered = normalizeOrder(drives)
        prefs.edit().putString(KEY_SEARCH_ORDER, ordered.joinToString(",") { it.key }).apply()
        _state.value = read()
    }

    private fun normalizeOrder(drives: List<NetdiskDrive>): List<NetdiskDrive> {
        val seen = LinkedHashSet<NetdiskDrive>()
        drives.forEach { seen.add(it) }
        NetdiskDrive.ordered.forEach { seen.add(it) }
        return seen.toList()
    }

    private fun read(): NetdiskState {
        val accounts = LinkedHashMap<String, NetdiskAccount>()
        for (drive in NetdiskDrive.ordered) {
            val cred = cipher.decryptOrNull(prefs.getString(KEY_CRED + drive.key, null))
            if (cred.isNullOrBlank() || !NetdiskCredentials.isUsable(drive, cred)) continue
            accounts[drive.key] = NetdiskAccount(
                drive = drive,
                loggedIn = true,
                accountId = prefs.getString(KEY_OWNER + drive.key, "").orEmpty(),
                verifiedAt = prefs.getLong(KEY_AT + drive.key, 0),
            )
        }
        return NetdiskState(
            accounts = accounts,
            order = parseOrder(prefs.getString(KEY_ORDER, null)),
            searchOrder = parseOrder(prefs.getString(KEY_SEARCH_ORDER, null)),
            syncOnSave = prefs.getBoolean(KEY_SYNC, true),
        )
    }

    private fun parseOrder(raw: String?): List<NetdiskDrive> {
        val keys = raw?.split(',')?.mapNotNull { NetdiskDrive.of(it) }.orEmpty()
        return normalizeOrder(keys)
    }

    private companion object {
        const val KEY_CRED = "cred_"
        const val KEY_OWNER = "owner_"
        const val KEY_AT = "verified_"
        const val KEY_ORDER = "drive_order"
        const val KEY_SEARCH_ORDER = "search_order"
        const val KEY_SYNC = "sync_on_save"
    }
}
