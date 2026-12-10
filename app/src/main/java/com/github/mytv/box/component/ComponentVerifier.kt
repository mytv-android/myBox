package com.github.mytv.box.component

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipFile

/** 组件安装包的校验与解压：只认 SHA-256（清单走 HTTPS 从 GitHub 取），不看 APK 签名。 */
object ComponentVerifier {

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return hex(md.digest())
    }

    fun sha256(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    fun checkSha256(file: File, expected: String) {
        if (!sha256(file).equals(expected.trim(), ignoreCase = true)) {
            throw SecurityException("校验失败：文件的 SHA-256 与清单不一致")
        }
    }

    /** 把 `lib/<abi>/` 下的 .so 解压到 [into]（只读），返回解压出的文件。 */
    fun extractLibraries(apk: File, abi: String, into: File): List<File> {
        into.mkdirs()
        val out = mutableListOf<File>()
        ZipFile(apk).use { zip ->
            val prefix = "lib/$abi/"
            for (entry in zip.entries()) {
                if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                val name = entry.name.substring(prefix.length)
                if ('/' in name || '\\' in name || !name.endsWith(".so")) continue
                val target = File(into, name)
                val tmp = File(into, "$name.tmp")
                zip.getInputStream(entry).use { input -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
                if (!tmp.renameTo(target)) throw IOException("无法写入 ${target.path}")
                target.setReadOnly()
                out += target
            }
        }
        if (out.isEmpty()) throw IOException("安装包里没有 $abi 的原生库")
        return out
    }

    private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
