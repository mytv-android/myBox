package com.github.mytv.box.library.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

/**
 * 媒体库的密钥材料（服务器令牌、SMB / WebDAV / AList 密码、TMDB 令牌）落盘前用 AES-256-GCM 加密。
 * 密钥默认放在 Android Keystore 里（[androidKeystore]），不出安全硬件、不随备份迁移；
 * 换设备或清数据后解不开时 [decryptOrNull] 返回 null，界面让用户重新输入。
 *
 * 密文格式：`g1:` + Base64URL(12 字节 IV ‖ 密文 ‖ 16 字节标签)。附加数据（AAD）固定为 [AAD]，
 * 防止别的用途的密文被挪过来解。没有用已废弃的 androidx.security:security-crypto。
 */
class SecretCipher(private val keyProvider: () -> SecretKey) {

    fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Keystore 的 GCM 密钥要求随机 IV 由系统生成，这里不自己传 IV
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        cipher.updateAAD(AAD)
        val iv = cipher.iv
        require(iv.size == IV_BYTES) { "意外的 IV 长度 ${iv.size}" }
        val sealed = cipher.doFinal(plain)
        // okio 的 Base64：API 24 没有 java.util.Base64，android.util.Base64 在 JVM 单元测试里又是空实现
        return PREFIX + (iv + sealed).toByteString().base64Url().trimEnd('=')
    }

    fun encrypt(plain: String): String = encrypt(plain.toByteArray(Charsets.UTF_8))

    /** 解密；格式不对、密钥变了、被篡改都抛 [GeneralSecurityException]。 */
    fun decrypt(token: String): ByteArray {
        if (!token.startsWith(PREFIX)) throw GeneralSecurityException("不是 myBox 的密文")
        val raw = token.substring(PREFIX.length).decodeBase64()?.toByteArray()
            ?: throw GeneralSecurityException("密文不是合法的 Base64")
        if (raw.size < IV_BYTES + TAG_BITS / 8) throw GeneralSecurityException("密文太短")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_BITS, raw, 0, IV_BYTES))
        cipher.updateAAD(AAD)
        return cipher.doFinal(raw, IV_BYTES, raw.size - IV_BYTES)
    }

    fun decryptString(token: String): String = String(decrypt(token), Charsets.UTF_8)

    /** 解不开返回 null（密钥丢失、数据损坏）。空串原样返回空串：没有设置过的密码不加密。 */
    fun decryptOrNull(token: String?): String? {
        if (token == null) return null
        if (token.isEmpty()) return ""
        return try {
            decryptString(token)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: IllegalStateException) {
            null
        }
    }

    /** 空串不加密（存空串），其余加密。 */
    fun encryptOrEmpty(plain: String?): String = if (plain.isNullOrEmpty()) "" else encrypt(plain)

    companion object {
        const val PREFIX = "g1:"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private val AAD = "myBox/media-library/v1".toByteArray(Charsets.UTF_8)

        const val DEFAULT_ALIAS = "mybox_media_library_secrets"

        /** Android Keystore 里的 AES-256 密钥；第一次用时生成。 */
        fun androidKeystore(alias: String = DEFAULT_ALIAS): SecretCipher {
            val lock = Any()
            var cached: SecretKey? = null
            return SecretCipher {
                cached ?: synchronized(lock) {
                    cached ?: loadOrCreateKeystoreKey(alias).also { cached = it }
                }
            }
        }

        private fun loadOrCreateKeystoreKey(alias: String): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
            return generator.generateKey()
        }
    }
}
