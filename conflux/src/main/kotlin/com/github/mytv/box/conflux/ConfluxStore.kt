package com.github.mytv.box.conflux

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * Conflux 扩展的本机存储：扩展包脚本、清单与用户配置、订阅目录、每个包的 KV。
 * 全部落在 `filesDir/conflux/` 下；卸载包时脚本、配置与 KV 一起删除。
 */
class ConfluxStore(context: Context, private val json: Json = ConfluxJson.json) {

    private val root = File(context.filesDir, "conflux").apply { mkdirs() }
    private val packagesDir = File(root, "packages").apply { mkdirs() }
    private val storageDir = File(root, "storage").apply { mkdirs() }
    private val stateFile = File(root, "state.json")

    private val lock = Any()
    private val _state = MutableStateFlow(readState())
    val state: StateFlow<ConfluxStateFile> = _state.asStateFlow()

    /** 包私有 KV 的内存副本；按包懒加载。 */
    private val kv = HashMap<String, MutableMap<String, StoredValue>>()

    private data class StoredValue(val value: JsonElement, val expiresAt: Long = 0)

    fun snapshot(): ConfluxStateFile = _state.value

    // ---- 包 ----

    fun scriptFile(packageId: String): File = File(packagesDir, fileName(packageId))

    fun readScript(packageId: String): String? = runCatching {
        val f = scriptFile(packageId)
        if (f.isFile) f.readText(Charsets.UTF_8) else null
    }.getOrNull()

    fun writeScript(packageId: String, text: String) {
        scriptFile(packageId).writeText(text, Charsets.UTF_8)
    }

    fun upsertPackage(record: ConfluxPackageRecord) {
        mutate { state ->
            val list = state.packages.toMutableList()
            val index = list.indexOfFirst { it.id == record.id }
            if (index >= 0) list[index] = record else list.add(record)
            state.copy(packages = list)
        }
    }

    fun removePackage(packageId: String) {
        mutate { state -> state.copy(packages = state.packages.filterNot { it.id == packageId }) }
        runCatching { scriptFile(packageId).delete() }
        synchronized(lock) { kv.remove(packageId) }
        runCatching { storageFile(packageId).delete() }
    }

    // ---- 订阅 ----

    fun upsertSubscription(subscription: ConfluxSubscription) {
        mutate { state ->
            val list = state.subscriptions.toMutableList()
            val index = list.indexOfFirst { it.url == subscription.url }
            if (index >= 0) list[index] = subscription else list.add(subscription)
            state.copy(subscriptions = list)
        }
    }

    fun removeSubscription(url: String) {
        mutate { state -> state.copy(subscriptions = state.subscriptions.filterNot { it.url == url }) }
    }

    // ---- 包私有 KV ----

    fun storageGet(packageId: String, key: String): JsonElement? = synchronized(lock) {
        val map = storage(packageId)
        val stored = map[key] ?: return null
        if (stored.expiresAt in 1..System.currentTimeMillis()) {
            map.remove(key)
            saveStorage(packageId)
            return null
        }
        stored.value
    }

    fun storageSet(packageId: String, key: String, value: JsonElement, ttlSeconds: Long?) = synchronized(lock) {
        val expires = ttlSeconds?.takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 1000 } ?: 0
        storage(packageId)[key] = StoredValue(value, expires)
        saveStorage(packageId)
        Unit
    }

    fun storageRemove(packageId: String, key: String) = synchronized(lock) {
        storage(packageId).remove(key)
        saveStorage(packageId)
        Unit
    }

    private fun storage(packageId: String): MutableMap<String, StoredValue> = kv.getOrPut(packageId) {
        val file = storageFile(packageId)
        val map = LinkedHashMap<String, StoredValue>()
        if (file.isFile) {
            runCatching { json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject }
                .getOrNull()
                ?.forEach { (k, v) ->
                    val obj = v as? JsonObject
                    if (obj != null && obj.containsKey("v")) {
                        map[k] = StoredValue(
                            obj["v"] ?: JsonNull,
                            (obj["e"] as? JsonPrimitive)?.content?.toLongOrNull() ?: 0,
                        )
                    } else {
                        map[k] = StoredValue(v)
                    }
                }
        }
        map
    }

    private fun saveStorage(packageId: String) {
        val map = kv[packageId] ?: return
        val out = JsonObject(map.mapValues { (_, v) -> JsonObject(mapOf("v" to v.value, "e" to JsonPrimitive(v.expiresAt))) })
        runCatching { storageFile(packageId).writeText(out.toString(), Charsets.UTF_8) }
            .onFailure { Log.w(TAG, "保存扩展存储失败：$packageId", it) }
    }

    private fun storageFile(packageId: String) = File(storageDir, fileName(packageId).removeSuffix(".js") + ".json")

    // ---- 文件 ----

    private fun readState(): ConfluxStateFile {
        if (!stateFile.isFile) return ConfluxStateFile()
        return runCatching { json.decodeFromString(ConfluxStateFile.serializer(), stateFile.readText(Charsets.UTF_8)) }
            .onFailure { Log.w(TAG, "读取 Conflux 状态失败，按空状态处理", it) }
            .getOrDefault(ConfluxStateFile())
    }

    private fun mutate(block: (ConfluxStateFile) -> ConfluxStateFile) {
        synchronized(lock) {
            val next = block(_state.value)
            _state.value = next
            write(next)
        }
    }

    private fun write(state: ConfluxStateFile) {
        runCatching {
            val tmp = File(root, "state.json.tmp")
            tmp.writeText(json.encodeToString(ConfluxStateFile.serializer(), state), Charsets.UTF_8)
            if (stateFile.exists()) stateFile.delete()
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure { Log.w(TAG, "保存 Conflux 状态失败", it) }
    }

    /** 包 id 是 reverse-DNS，直接做文件名不安全；只留安全字符，碰撞时用哈希兜底。 */
    private fun fileName(packageId: String): String {
        val safe = packageId.map { c -> if (c.isLetterOrDigit() || c == '.' || c == '_' || c == '-') c else '_' }.joinToString("")
        return if (safe.isNotBlank()) "$safe.js" else "pkg-${packageId.hashCode().toUInt().toString(16)}.js"
    }

    private companion object {
        const val TAG = "Conflux"
    }
}
