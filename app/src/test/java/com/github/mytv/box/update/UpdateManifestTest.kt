package com.github.mytv.box.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesReleaseManifest() {
        val raw = """
            {
              "schema": "mybox.update",
              "channel": "stable",
              "versionCode": 131,
              "versionName": "1.0",
              "tag": "v1.0.131",
              "publishedAt": "2026-10-20T08:00:00Z",
              "minSdk": 24,
              "packages": {
                "com.github.mytv.box": {
                  "arm64-v8a": {
                    "url": "https://github.com/mytv-android/myBox/releases/download/v1.0.131/myBox-arm64-v8a.apk",
                    "size": 19293798,
                    "sha256": "8b0f9c4e"
                  }
                }
              },
              "notes": ["修复换台失败时没有记录原因。"]
            }
        """.trimIndent()

        val manifest = json.decodeFromString<UpdateManifest>(raw)

        assertEquals("mybox.update", manifest.schema)
        assertEquals(131, manifest.versionCode)
        assertEquals("1.0", manifest.versionName)
        assertEquals(24, manifest.minSdk)
        assertEquals(19293798L, manifest.packages.getValue("com.github.mytv.box").getValue("arm64-v8a").size)
        assertEquals(1, manifest.notes.size)
    }

    @Test
    fun requiresExactly64HexCharactersForSha256() {
        val valid = "8b0f9c4e".repeat(8)
        assertTrue(ApkAsset("u", 1, valid).hasValidSha256())
        assertTrue(ApkAsset("u", 1, valid.uppercase()).hasValidSha256())
        assertFalse(ApkAsset("u", 1, valid.dropLast(1)).hasValidSha256())
        assertFalse(ApkAsset("u", 1, valid + "0").hasValidSha256())
        assertFalse(ApkAsset("u", 1, "g".repeat(64)).hasValidSha256())
        assertFalse(ApkAsset("u", 1, " $valid").hasValidSha256())
    }

    @Test
    fun ignoresUnknownFieldsForForwardCompatibility() {
        val raw = """
            {
              "schema": "mybox.update",
              "channel": "stable",
              "versionCode": 132,
              "versionName": "1.0",
              "tag": "v1.0.132",
              "futureField": {"nested": true},
              "packages": {}
            }
        """.trimIndent()

        val manifest = json.decodeFromString<UpdateManifest>(raw)

        assertEquals(132, manifest.versionCode)
    }

    @Test
    fun installerDeclaresSessionPermissionsAndStaticReceivers() {
        val manifest = locate("src/main/AndroidManifest.xml").readText()

        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertTrue(manifest.contains("android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"))
        assertTrue(manifest.contains("android:name=\".update.InstallStatusReceiver\""))
        assertTrue(manifest.contains("android:name=\".update.PackageReplacedReceiver\""))
        assertTrue(manifest.contains("android.intent.action.MY_PACKAGE_REPLACED"))
        assertFalse("主安装路径不能再打开 APK Intent", manifest.contains("android.intent.action.INSTALL_PACKAGE"))
        assertFalse("主安装路径不再需要 APK MIME 查询", manifest.contains("application/vnd.android.package-archive"))
    }

    private fun locate(relative: String): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val hit = listOf(java.io.File(dir, relative), java.io.File(dir, "app/$relative"))
                .firstOrNull { it.isFile }
            if (hit != null) return hit
            dir = dir.parentFile
        }
        throw AssertionError("找不到 $relative")
    }
}
