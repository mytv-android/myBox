package com.github.mytv.box.sync

import com.github.mytv.box.library.crypto.SecretCipher
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

// ---------------------------------------------------------------------------------------------
// 同步在本机的几份文件：
// - files/sync/account.json      账号位置（地址、用户名、目录、Gist ID）和开关，不含密码，可以随系统备份迁移；
// - files/sync/credentials.bin   密码和令牌，Android Keystore 的 AES-GCM 密钥加密（[SecretCipher]）。
//                                 data_extraction_rules.xml / backup_rules.xml 都排除它：换了设备密钥解不开；
// - files/sync-state/            本机的设备编号、名字、上次同步的快照、影子（本机每条记录的改动时间），
//                                 不在备份范围里：恢复到另一台设备上会把那台设备的数据当成「被删掉了」。
// 写文件一律先写临时文件再改名，写一半断电不会留下半个 JSON。
// ---------------------------------------------------------------------------------------------

private val storeJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

internal fun File.writeAtomically(text: String) {
    parentFile?.mkdirs()
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text, Charsets.UTF_8)
    if (!tmp.renameTo(this)) {
        delete()
        if (!tmp.renameTo(this)) {
            writeText(text, Charsets.UTF_8)
            tmp.delete()
        }
    }
}

/** 密码和令牌的加密存储。解不开（换了设备、清了密钥）时返回 null，界面让用户重新输入。 */
class SyncSecretStore(private val file: File, private val cipher: SecretCipher) {

    @Serializable
    private data class Stored(val password: String = "", val token: String = "")

    @Synchronized
    fun load(): SyncCredentials? {
        if (!file.isFile) return null
        val plain = cipher.decryptOrNull(runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()) ?: return null
        val stored = runCatching { storeJson.decodeFromString(Stored.serializer(), plain) }.getOrNull() ?: return null
        return SyncCredentials(stored.password, stored.token)
    }

    @Synchronized
    fun save(credentials: SyncCredentials) {
        val plain = storeJson.encodeToString(Stored.serializer(), Stored(credentials.password, credentials.token))
        file.writeAtomically(cipher.encrypt(plain))
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    companion object {
        const val FILE_NAME = "credentials.bin"
    }
}

/** 本机的同步设置：账号位置 + 开关。 */
@Serializable
data class SyncPrefs(
    val account: SyncAccount? = null,
    /** 关掉的分类（默认全开）。 */
    val disabled: Set<SyncCategory> = emptySet(),
    val autoSync: Boolean = true,
    val wifiOnly: Boolean = false,
) {
    val categories: Set<SyncCategory> get() = SyncCategory.entries.toSet() - disabled
    val sections: Set<SyncSection> get() = SyncSection.of(categories)
}

/** 本机状态：设备、上次同步、快照、影子。 */
@Serializable
data class SyncLocalState(
    val deviceId: String = "",
    /** 用户自己起的名字；空 = 用默认的（「这台手机」+ 型号）。 */
    val deviceName: String = "",
    /** 快照属于哪个账号（[SyncAccount.identity]）；换了账号就作废。 */
    val baseIdentity: String = "",
    val lastSyncAt: Long = 0,
    val lastError: String = "",
    /** 最近一次看到的云端设备列表（离线时也能显示）。 */
    val devices: List<SyncDevice> = emptyList(),
)

/**
 * 配置地址改动的记录（设计稿 S23）：同步按地址做键，用户把「改地址」当成一次修改，
 * 所以记下原地址（稳定键）→ 现地址，以及上次看到的地址 → 名称，用来认出「同名的一条换了地址」。
 */
@Serializable
data class ConfigAliasState(
    val aliases: Map<String, String> = emptyMap(),
    val known: Map<String, String> = emptyMap(),
)

/** 读写上面三类文件。[root] 是 filesDir。 */
class SyncFiles(root: File) {
    val dir = File(root, "sync")
    val stateDir = File(root, "sync-state")
    private val prefsFile = File(dir, "account.json")
    private val stateFile = File(stateDir, "state.json")
    private val baseFile = File(stateDir, "base.json")
    private val shadowFile = File(stateDir, "shadow.json")
    private val configAliasFile = File(stateDir, "config-alias.json")

    val credentialsFile: File get() = File(dir, SyncSecretStore.FILE_NAME)

    @Synchronized
    fun prefs(): SyncPrefs = read(prefsFile, SyncPrefs.serializer()) ?: SyncPrefs()

    @Synchronized
    fun savePrefs(prefs: SyncPrefs) = prefsFile.writeAtomically(storeJson.encodeToString(SyncPrefs.serializer(), prefs))

    @Synchronized
    fun state(): SyncLocalState = read(stateFile, SyncLocalState.serializer()) ?: SyncLocalState()

    @Synchronized
    fun saveState(state: SyncLocalState) = stateFile.writeAtomically(storeJson.encodeToString(SyncLocalState.serializer(), state))

    /** 上次同步的快照（只有分区）。 */
    @Synchronized
    fun base(): SyncSections? = read(baseFile, SyncDocument.serializer())?.sections

    @Synchronized
    fun saveBase(sections: SyncSections?) {
        if (sections == null) baseFile.delete() else baseFile.writeAtomically(SyncDocument.encode(SyncDocument(sections = sections)))
    }

    /** 影子：本机每个分区上次看到的样子。没有这个分区 = 还没看过。 */
    @Synchronized
    fun shadow(): SyncSections = read(shadowFile, SyncDocument.serializer())?.sections.orEmpty()

    @Synchronized
    fun saveShadow(sections: SyncSections) = shadowFile.writeAtomically(SyncDocument.encode(SyncDocument(sections = sections)))

    /** 配置地址改动的记录：原地址 → 现地址、地址 → 名称。 */
    @Synchronized
    fun configAliases(): ConfigAliasState = read(configAliasFile, ConfigAliasState.serializer()) ?: ConfigAliasState()

    @Synchronized
    fun saveConfigAliases(state: ConfigAliasState) =
        configAliasFile.writeAtomically(storeJson.encodeToString(ConfigAliasState.serializer(), state))

    private fun <T> read(file: File, serializer: kotlinx.serialization.KSerializer<T>): T? {
        if (!file.isFile) return null
        return runCatching { storeJson.decodeFromString(serializer, file.readText(Charsets.UTF_8)) }.getOrNull()
    }
}
