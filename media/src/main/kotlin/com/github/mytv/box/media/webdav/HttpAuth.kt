package com.github.mytv.box.media.webdav

import okhttp3.Authenticator
import okhttp3.Challenge
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicInteger

/** 服务端给的 Digest 质询（RFC 7616）。 */
internal data class DigestChallenge(
    val realm: String,
    val nonce: String,
    val opaque: String?,
    /** `MD5`（默认）、`MD5-sess`、`SHA-256`、`SHA-256-sess`。 */
    val algorithm: String,
    /** 服务端提供了 `qop=auth` 时为 `auth`，否则为 null（RFC 2069 兼容模式）。 */
    val qop: String?,
    val stale: Boolean,
) {
    companion object {
        fun from(challenge: Challenge): DigestChallenge? {
            val params = challenge.authParams.entries.associate { (k, v) -> k.orEmpty().lowercase() to v }
            val nonce = params["nonce"] ?: return null
            val qops = params["qop"]?.split(',')?.map { it.trim().lowercase() }.orEmpty()
            val algorithm = params["algorithm"]?.trim()?.ifEmpty { null } ?: "MD5"
            if (algorithm.uppercase() !in SUPPORTED) return null
            return DigestChallenge(
                realm = params["realm"].orEmpty(),
                nonce = nonce,
                opaque = params["opaque"],
                algorithm = algorithm,
                qop = if ("auth" in qops || qops.isEmpty() && params.containsKey("qop")) "auth" else null,
                stale = params["stale"].equals("true", ignoreCase = true),
            )
        }

        private val SUPPORTED = setOf("MD5", "MD5-SESS", "SHA-256", "SHA-256-SESS")
    }
}

/**
 * Basic + Digest 认证（OkHttp 拦截器 + 认证器）：
 * - 用户名和密码都为空时**不发** `Authorization`（§4.9.1）；
 * - 默认抢先发 Basic；收到 `WWW-Authenticate: Digest` 后改用 Digest，并缓存质询，后续请求抢先带上（nc 递增）；
 * - 同一个 nonce 再次 401 且不是 stale → 判定密码错误，不再重试。
 */
internal class HttpAuth(private val username: String, private val password: String) : Interceptor, Authenticator {

    val hasCredentials: Boolean get() = username.isNotEmpty() || password.isNotEmpty()

    @Volatile
    var digest: DigestChallenge? = null
        private set

    private val nonceCount = AtomicInteger(0)

    /** 是否已经确定服务端要 Digest（播放时就不能只靠静态请求头了）。 */
    val usesDigest: Boolean get() = digest != null

    /** 给播放器的静态头：只有 Basic 能这样给。 */
    fun basicHeader(): String? = if (hasCredentials && !usesDigest) Credentials.basic(username, password, Charsets.UTF_8) else null

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!hasCredentials || request.header("Authorization") != null) return chain.proceed(request)
        val challenge = digest
        val header = if (challenge != null) digestHeader(challenge, request.method, request.url) else Credentials.basic(username, password, Charsets.UTF_8)
        return chain.proceed(request.newBuilder().header("Authorization", header).build())
    }

    override fun authenticate(route: Route?, response: Response): Request? {
        if (!hasCredentials || response.code != 401) return null
        if (priorCount(response) >= 3) return null
        val challenges = response.challenges()
        val prior = response.request.header("Authorization")
        val digestChallenge = challenges.firstOrNull { it.scheme.equals("Digest", ignoreCase = true) }?.let(DigestChallenge::from)
        if (digestChallenge != null) {
            val usedDigest = prior?.startsWith("Digest", ignoreCase = true) == true
            if (usedDigest && !digestChallenge.stale && digest?.nonce == digestChallenge.nonce) return null
            digest = digestChallenge
            nonceCount.set(0)
            val header = digestHeader(digestChallenge, response.request.method, response.request.url)
            return response.request.newBuilder().header("Authorization", header).build()
        }
        val basicOffered = challenges.any { it.scheme.equals("Basic", ignoreCase = true) }
        if (basicOffered && prior?.startsWith("Basic", ignoreCase = true) != true) {
            return response.request.newBuilder().header("Authorization", Credentials.basic(username, password, Charsets.UTF_8)).build()
        }
        return null
    }

    private fun priorCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count++
            prior = prior.priorResponse
        }
        return count
    }

    fun digestHeader(challenge: DigestChallenge, method: String, url: HttpUrl, cnonce: String = newCnonce()): String {
        val uri = url.encodedPath + (url.encodedQuery?.let { "?$it" } ?: "")
        val nc = "%08x".format(nonceCount.incrementAndGet())
        return digestHeader(challenge, username, password, method, uri, nc, cnonce)
    }

    companion object {
        private val random = SecureRandom()

        private fun newCnonce(): String = ByteArray(8).also(random::nextBytes).joinToString("") { "%02x".format(it) }

        /** 纯函数，便于用 RFC 2617 §3.5 的黄金向量自测。 */
        fun digestHeader(
            challenge: DigestChallenge,
            username: String,
            password: String,
            method: String,
            uri: String,
            nc: String,
            cnonce: String,
        ): String {
            val algorithm = challenge.algorithm.uppercase()
            val hashName = if (algorithm.startsWith("SHA-256")) "SHA-256" else "MD5"
            fun h(s: String): String = MessageDigest.getInstance(hashName).digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
            var ha1 = h("$username:${challenge.realm}:$password")
            if (algorithm.endsWith("-SESS")) ha1 = h("$ha1:${challenge.nonce}:$cnonce")
            val ha2 = h("$method:$uri")
            val response = if (challenge.qop != null) {
                h("$ha1:${challenge.nonce}:$nc:$cnonce:${challenge.qop}:$ha2")
            } else {
                h("$ha1:${challenge.nonce}:$ha2")
            }
            return buildString {
                append("Digest username=\"").append(quote(username)).append('"')
                append(", realm=\"").append(quote(challenge.realm)).append('"')
                append(", nonce=\"").append(quote(challenge.nonce)).append('"')
                append(", uri=\"").append(quote(uri)).append('"')
                append(", algorithm=").append(challenge.algorithm)
                append(", response=\"").append(response).append('"')
                if (challenge.qop != null) append(", qop=").append(challenge.qop).append(", nc=").append(nc).append(", cnonce=\"").append(cnonce).append('"')
                challenge.opaque?.let { append(", opaque=\"").append(quote(it)).append('"') }
            }
        }

        private fun quote(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
