package com.github.mytv.box.component

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 组件清单的选版本规则，与安装包的 SHA-256 校验、原生库解压。 */
class ComponentsManifestTest {
    @get:Rule val tmp = TemporaryFolder()

    private val python = RuntimeComponent.Python

    private fun release(revision: Int, compat: String = python.compat, abis: List<String> = listOf("arm64-v8a", "x86_64")) =
        ComponentRelease(
            id = python.key, compat = compat, revision = revision,
            files = abis.associateWith { ComponentFile("python-$compat-r$revision-$it.apk", 1, "00") },
        )

    @Test fun `同 compat 里取本机 ABI 有文件的最大 revision`() {
        val m = ComponentsManifest(
            components = listOf(
                release(1),
                release(3, abis = listOf("arm64-v8a")),
                release(2),
                release(9, compat = "api0"),
            ),
        )
        assertEquals(2, m.latest(python, "x86_64")?.revision)
        assertEquals(3, m.latest(python, "arm64-v8a")?.revision)
        assertNull(m.latest(python, "armeabi-v7a"))
        assertNull(m.latest(RuntimeComponent.Torrent, "x86_64"))
    }

    @Test fun `解析 tools components py 生成的清单`() {
        val text = """
            {"schema": "mybox.components", "updatedAt": "2026-12-09T00:00:00Z", "mirrors": ["https://mirror.example/"],
             "components": [{"id": "python", "compat": "${python.compat}", "revision": 1, "version": "Python 3.10",
                             "files": {"x86_64": {"name": "python-a-r1-x86_64.apk", "size": 12, "sha256": "ab"}}, "extra": true}]}
        """.trimIndent()
        val m = Json { ignoreUnknownKeys = true }.decodeFromString(ComponentsManifest.serializer(), text)
        assertEquals(ComponentsManifest.SCHEMA, m.schema)
        assertEquals(listOf("https://mirror.example/"), m.mirrors)
        assertEquals(12L, m.latest(python, "x86_64")?.files?.get("x86_64")?.size)
    }

    @Test fun `有更新只看 revision 变大`() {
        val installed = InstalledComponent(python.key, python.compat, 2, abi = "x86_64", dir = "d")
        assertTrue(ComponentStatus(python, installed, release(3), loaded = false, task = null).updateAvailable)
        assertFalse(ComponentStatus(python, installed, release(2), loaded = false, task = null).updateAvailable)
        assertFalse(ComponentStatus(python, null, release(3), loaded = false, task = null).updateAvailable)
        assertTrue(ComponentStatus(python, installed, null, false, ComponentTask.Verifying).busy)
    }

    @Test fun `SHA-256 不一致时拒绝`() {
        val f = tmp.newFile("a.apk").apply { writeText("hello") }
        val sha = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        assertEquals(sha, ComponentVerifier.sha256(f))
        ComponentVerifier.checkSha256(f, sha.uppercase() + "\n")
        assertThrows(SecurityException::class.java) { ComponentVerifier.checkSha256(f, "0".repeat(64)) }
    }

    @Test fun `只解压本机 ABI 的 so，跳过子目录和其它文件`() {
        val apk = zip(
            "lib/x86_64/liba.so" to "a",
            "lib/x86_64/libb.so" to "b",
            "lib/x86_64/sub/libc.so" to "c",
            "lib/x86_64/readme.txt" to "t",
            "lib/arm64-v8a/liba.so" to "arm",
            "classes.dex" to "dex",
        )
        val out = File(tmp.root, "lib")
        val files = ComponentVerifier.extractLibraries(apk, "x86_64", out)
        assertEquals(listOf("liba.so", "libb.so"), files.map { it.name }.sorted())
        assertEquals("a", File(out, "liba.so").readText())
        assertFalse(File(out, "liba.so").canWrite())
        assertEquals(setOf("liba.so", "libb.so"), out.list()!!.toSet())
    }

    @Test fun `没有本机 ABI 的原生库时报错`() {
        val apk = zip("lib/arm64-v8a/liba.so" to "arm")
        assertThrows(IOException::class.java) { ComponentVerifier.extractLibraries(apk, "x86_64", File(tmp.root, "lib")) }
    }

    private fun zip(vararg entries: Pair<String, String>): File {
        val f = tmp.newFile("c${entries.size}.apk")
        ZipOutputStream(f.outputStream()).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return f
    }
}
