package com.github.mytv.box.library

import com.github.mytv.box.library.crypto.SecretCipher
import java.security.GeneralSecurityException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** AES-GCM 加解密往返（JVM 上用软件密钥代替 Android Keystore，算法与格式相同）。 */
class SecretCipherTest {
    private fun key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun roundTrip() {
        val k = key()
        val cipher = SecretCipher { k }
        val secrets = listOf("hunter2", "smb://lin:密码@192.168.1.10/影视", "eyJhbGciOiJIUzI1NiJ9." + "x".repeat(300), "a")
        for (s in secrets) {
            val token = cipher.encrypt(s)
            assertTrue(token.startsWith(SecretCipher.PREFIX))
            // 单个字母在随机的 base64 密文里本来就可能出现，只对有意义长度的明文做这项检查
            if (s.length >= 4) assertTrue("密文里不能出现明文", !token.contains(s))
            assertEquals(s, cipher.decryptString(token))
        }
    }

    @Test
    fun randomIvMakesTokensDifferent() {
        val k = key()
        val cipher = SecretCipher { k }
        assertNotEquals(cipher.encrypt("same"), cipher.encrypt("same"))
    }

    @Test
    fun tamperedOrForeignTokensFail() {
        val k = key()
        val cipher = SecretCipher { k }
        val token = cipher.encrypt("password")
        val chars = token.toCharArray()
        val i = chars.size - 3
        chars[i] = if (chars[i] == 'A') 'B' else 'A'
        try {
            cipher.decrypt(String(chars))
            fail("篡改过的密文应该解不开")
        } catch (_: GeneralSecurityException) {
        }
        assertNull(cipher.decryptOrNull(String(chars)))
        // 换了密钥（重装、换设备）解不开
        assertNull(SecretCipher { key() }.decryptOrNull(token))
        // 不是我们的格式
        assertNull(cipher.decryptOrNull("plain-text"))
    }

    @Test
    fun emptyAndNull() {
        val cipher = SecretCipher { key() }
        assertEquals("", cipher.encryptOrEmpty(""))
        assertEquals("", cipher.encryptOrEmpty(null))
        assertEquals("", cipher.decryptOrNull(""))
        assertNull(cipher.decryptOrNull(null))
    }
}
