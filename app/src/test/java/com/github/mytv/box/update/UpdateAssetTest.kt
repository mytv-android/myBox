package com.github.mytv.box.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 应用内更新按正在运行的 ABI 选安装包。 */
class UpdateAssetTest {
    private val pkg = "com.github.mytv.box"
    private fun asset(abi: String) = ApkAsset("https://example.com/myBox-$abi.apk", 1, abi)

    private fun manifest(vararg abis: String, apk: ApkAsset? = null) = UpdateManifest(
        versionCode = 2,
        versionName = "1.0",
        tag = "v1.0.2",
        apk = apk,
        packages = mapOf(pkg to abis.associateWith { asset(it) }),
    )

    @Test fun `先取正在运行的 ABI，而不是设备支持的第一个`() {
        // 64 位设备上装的是 32 位包（比如电视盒子）：更新也要继续用 32 位包
        val m = manifest("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        assertEquals("armeabi-v7a", UpdateRepository.pickAsset(m, pkg, "armeabi-v7a", listOf("arm64-v8a", "armeabi-v7a"))?.sha256)
        assertEquals("arm64-v8a", UpdateRepository.pickAsset(m, pkg, "arm64-v8a", listOf("arm64-v8a", "armeabi-v7a"))?.sha256)
    }

    @Test fun `运行的 ABI 没有包时按设备支持的顺序退回`() {
        val m = manifest("armeabi-v7a")
        assertEquals("armeabi-v7a", UpdateRepository.pickAsset(m, pkg, "arm64-v8a", listOf("arm64-v8a", "armeabi-v7a"))?.sha256)
    }

    @Test fun `旧格式的通用包只在没有单 ABI 包时用`() {
        val universal = ApkAsset("https://example.com/myBox.apk", 1, "universal")
        assertEquals("universal", UpdateRepository.pickAsset(manifest(apk = universal), pkg, "x86_64", listOf("x86_64"))?.sha256)
        assertEquals("x86_64", UpdateRepository.pickAsset(manifest("x86_64", apk = universal), pkg, "x86_64", listOf("x86_64"))?.sha256)
    }

    @Test fun `别的包名或没有能装的包时为空`() {
        assertNull(UpdateRepository.pickAsset(manifest("arm64-v8a"), "com.other", "arm64-v8a", listOf("arm64-v8a")))
        assertNull(UpdateRepository.pickAsset(manifest("arm64-v8a"), pkg, "x86", listOf("x86")))
    }
}
