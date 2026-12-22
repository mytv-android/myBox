package com.github.mytv.box.harness

import android.content.Context
import com.github.mytv.box.library.crypto.SecretCipher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer

/** SharedPreferences 里的非敏感 myHarness 设置；API Key 单独用 Keystore 加密存放。 */
data class HarnessPrefs(
    val profiles: List<ProviderProfile> = emptyList(),
    val activeProfileId: String? = null,
    val overlayEnabled: Boolean = true,
    val lastAgentId: String = DefaultAgents.AUTO,
    val ttsEnabled: Boolean = false,
) {
    val activeProfile: ProviderProfile? get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()
}

/**
 * myHarness 的本地存储：模型配置（不含密钥）、当前配置、悬浮开关与偏好存 SharedPreferences；
 * API Key 用 Android Keystore 的 AES-GCM 单独加密后存私有 SharedPreferences，不进备份、日志或诊断。
 */
class HarnessStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("harness", Context.MODE_PRIVATE)
    private val secretPrefs = context.getSharedPreferences("harness_secure", Context.MODE_PRIVATE)
    private val cipher = SecretCipher.androidKeystore("mybox_harness_secrets")
    private val json = HarnessJson
    private val listSerializer = ListSerializer(ProviderProfile.serializer())

    private val _state = MutableStateFlow(read())
    val state: StateFlow<HarnessPrefs> = _state.asStateFlow()

    private fun read(): HarnessPrefs {
        val profiles = runCatching {
            prefs.getString(KEY_PROFILES, null)?.let { json.decodeFromString(listSerializer, it) }
        }.getOrNull().orEmpty()
        val active = prefs.getString(KEY_ACTIVE, null)?.takeIf { id -> profiles.any { it.id == id } } ?: profiles.firstOrNull()?.id
        return HarnessPrefs(
            profiles = profiles,
            activeProfileId = active,
            overlayEnabled = prefs.getBoolean(KEY_OVERLAY, true),
            lastAgentId = prefs.getString(KEY_AGENT, DefaultAgents.AUTO) ?: DefaultAgents.AUTO,
            ttsEnabled = prefs.getBoolean(KEY_TTS, false),
        )
    }

    private fun write(next: HarnessPrefs) {
        prefs.edit()
            .putString(KEY_PROFILES, json.encodeToString(listSerializer, next.profiles))
            .putString(KEY_ACTIVE, next.activeProfileId)
            .putBoolean(KEY_OVERLAY, next.overlayEnabled)
            .putString(KEY_AGENT, next.lastAgentId)
            .putBoolean(KEY_TTS, next.ttsEnabled)
            .apply()
        _state.value = next
    }

    /**
     * 保存配置。[apiKey] 为 null 表示不改已存的密钥（编辑时留空），空串表示清除密钥。
     */
    fun saveProfile(profile: ProviderProfile, apiKey: String? = null) {
        val clean = profile.copy(
            name = profile.name.trim().ifBlank { profile.kind.label },
            baseUrl = profile.baseUrl.trim().ifBlank { profile.kind.defaultBaseUrl },
            model = profile.model.trim(),
            apiVersion = profile.apiVersion.trim(),
        )
        if (apiKey != null) {
            if (apiKey.isBlank()) secretPrefs.edit().remove(secretKey(clean.id)).apply()
            else secretPrefs.edit().putString(secretKey(clean.id), cipher.encrypt(apiKey.trim())).apply()
        }
        val current = _state.value
        val exists = current.profiles.any { it.id == clean.id }
        val profiles = if (exists) current.profiles.map { if (it.id == clean.id) clean else it } else current.profiles + clean
        val active = current.activeProfileId ?: clean.id
        write(current.copy(profiles = profiles, activeProfileId = active))
    }

    fun deleteProfile(id: String) {
        val current = _state.value
        val profiles = current.profiles.filterNot { it.id == id }
        val active = current.activeProfileId?.takeIf { a -> profiles.any { it.id == a } } ?: profiles.firstOrNull()?.id
        secretPrefs.edit().remove(secretKey(id)).apply()
        write(current.copy(profiles = profiles, activeProfileId = active))
    }

    fun setActive(id: String) {
        val current = _state.value
        if (current.profiles.none { it.id == id }) return
        write(current.copy(activeProfileId = id))
    }

    fun setOverlayEnabled(enabled: Boolean) = write(_state.value.copy(overlayEnabled = enabled))

    fun setLastAgent(id: String) = write(_state.value.copy(lastAgentId = id))

    fun setTtsEnabled(enabled: Boolean) = write(_state.value.copy(ttsEnabled = enabled))

    /** 只更新配置元数据（模型列表、测试结果），不触碰密钥。 */
    fun updateProfile(id: String, transform: (ProviderProfile) -> ProviderProfile) {
        val current = _state.value
        val profiles = current.profiles.map { if (it.id == id) transform(it).copy(id = id) else it }
        write(current.copy(profiles = profiles))
    }

    /** 解出 API Key；解不开返回 null（换设备或清数据后需要重新填写）。 */
    fun apiKey(id: String): String? {
        val token = secretPrefs.getString(secretKey(id), null) ?: return null
        return runCatching { cipher.decryptString(token) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun hasKey(id: String): Boolean = apiKey(id) != null

    private fun secretKey(id: String) = "key_$id"

    private companion object {
        const val KEY_PROFILES = "profiles"
        const val KEY_ACTIVE = "active_profile"
        const val KEY_OVERLAY = "overlay_enabled"
        const val KEY_AGENT = "last_agent"
        const val KEY_TTS = "tts_enabled"
    }
}
