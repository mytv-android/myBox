package com.github.mytv.box.netdisk

import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64

/** 登录接口地址；测试里换成 MockWebServer。 */
data class NetdiskEndpoints(
    val quarkUop: String = "https://uop.quark.cn",
    val quarkSu: String = "https://su.quark.cn",
    val quarkPan: String = "https://pan.quark.cn",
    val quarkDrive: String = "https://drive-pc.quark.cn",
    val ucOpen: String = "https://api.open.uc.cn",
    val ucSu: String = "https://su.uc.cn",
    val ucDrive: String = "https://drive.uc.cn",
    val baiduPassport: String = "https://passport.baidu.com",
    val baiduWappass: String = "https://wappass.baidu.com",
    val baiduPan: String = "https://pan.baidu.com",
    val aliPassport: String = "https://passport.aliyundrive.com",
    val pan115: String = "https://qrcodeapi.115.com",
    val pan123: String = "https://login.123pan.com",
)

/**
 * 网盘扫码登录（移植自 MarcoMovie `NetdiskAuthService` / `ExtendedQrLogin`）：
 * 夸克、UC、百度、阿里云盘走各家网页扫码换 Cookie；115、123 走第一方扫码接口。
 * 二维码内容只在本机用 ZXing 编码，不发给第三方图片服务。
 *
 * 一次扫码一个 [QrSession]：开启 → 界面每 2 秒 [poll]，[Result.state] 变 Confirmed 时拿 [Result.credential]。
 * 网络异常以 Error 状态返回，不抛给界面。
 */
class NetdiskAuth(
    private val http: OkHttpClient,
    private val endpoints: NetdiskEndpoints = NetdiskEndpoints(),
) {
    enum class State { Waiting, Scanned, Confirmed, Expired, Error }

    data class Result(
        val state: State,
        val credential: String = "",
        val ownerId: String = "",
        val message: String = "",
    )

    /** 扫码会话；[qrUrl] 给 ZXing 编码，[token]/[extra] 是轮询参数。 */
    class QrSession internal constructor(val drive: NetdiskDrive) {
        var qrUrl: String = ""
            internal set
        var token: String = ""
            internal set
        var extra: String = ""
            internal set
        internal val cookies = LinkedHashMap<String, String>()
        internal var cachedTicket: String = ""
        val createdAtMs: Long = System.currentTimeMillis()
    }

    suspend fun start(drive: NetdiskDrive): QrSession = withContext(Dispatchers.IO) {
        when (drive) {
            NetdiskDrive.Quark -> startQuark()
            NetdiskDrive.Uc -> startUc()
            NetdiskDrive.Baidu -> startBaidu()
            NetdiskDrive.Ali -> startAli()
            NetdiskDrive.Pan115 -> start115()
            NetdiskDrive.Pan123 -> start123()
            else -> throw IOException("${drive.title}暂不支持扫码，请填写 Cookie")
        }
    }

    suspend fun poll(session: QrSession): Result = withContext(Dispatchers.IO) {
        try {
            if (System.currentTimeMillis() - session.createdAtMs > 5 * 60_000L) {
                return@withContext expired("本次授权已取消或过期，请刷新二维码")
            }
            when (session.drive) {
                NetdiskDrive.Quark -> pollQuark(session)
                NetdiskDrive.Uc -> pollUc(session)
                NetdiskDrive.Baidu -> pollBaidu(session)
                NetdiskDrive.Ali -> pollAli(session)
                NetdiskDrive.Pan115 -> poll115(session)
                NetdiskDrive.Pan123 -> poll123(session)
                else -> Result(State.Error, message = "不支持的网盘类型")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: IOException) {
            Result(State.Error, message = e.message ?: "网络错误")
        } catch (t: Throwable) {
            Result(State.Error, message = t.javaClass.simpleName)
        }
    }

    /** 已安装对应 App 时可以直接跳过去确认登录；115 / 123 没有深链，回落到浏览器打开二维码。 */
    fun appLinks(session: QrSession): List<String> {
        val encoded = urlEncode(session.qrUrl)
        return when (session.drive) {
            NetdiskDrive.Quark -> listOf("qklink://open?url=$encoded", "qklink://")
            NetdiskDrive.Uc -> listOf("uclink://open?url=$encoded", "uclink://")
            NetdiskDrive.Baidu -> listOf("baiduboxapp://", "bdnetdisk://")
            NetdiskDrive.Ali -> listOf("smartdrive://", "alipan://")
            NetdiskDrive.Pan115, NetdiskDrive.Pan123 ->
                listOf(session.qrUrl).filter { it.startsWith("https://") }
            else -> emptyList()
        }
    }

    // ------------------------------------------------------------------------------ 夸克

    private suspend fun startQuark(): QrSession {
        val now = System.currentTimeMillis()
        val url = "${endpoints.quarkUop}/cas/ajax/getTokenForQrcodeLogin?client_id=532&v=1.2&request_id=$now"
        val json = parseJson(httpGet(url, quarkHeaders(), 12_000, null).body)
        val status = json.int("status")
        if (status != 2000000) throw IOException("获取夸克登录二维码失败（status=$status）")
        val token = json.obj("data")?.obj("members")?.string("token").orEmpty()
        if (token.isEmpty()) throw IOException("夸克二维码 token 为空")
        val qr = "${endpoints.quarkSu}/4_eMHBJ?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt" +
            "&token=${urlEncode(token)}&client_id=532&ssb=weblogin" +
            "&uc_biz_str=S%3Acustom%7COPT%3ASAREA%400%7COPT%3AIMMERSIVE%401%7COPT%3ABACK_BTN_STYLE%400"
        return QrSession(NetdiskDrive.Quark).apply {
            qrUrl = qr
            this.token = token
        }
    }

    private suspend fun pollQuark(session: QrSession): Result {
        var ticket = session.cachedTicket
        if (ticket.isEmpty()) {
            val now = System.currentTimeMillis()
            val url = "${endpoints.quarkUop}/cas/ajax/getServiceTicketByQrcodeToken?client_id=532&v=1.2" +
                "&token=${urlEncode(session.token)}&request_id=$now"
            val json = parseJson(httpGet(url, quarkHeaders(), 12_000, null).body)
            val status = json.int("status")
            if (status == 50004001) return Result(State.Waiting, message = "等待夸克 App 扫码")
            if (status == 50004002) return expired("二维码已过期，请刷新")
            if (status != 2000000) return Result(State.Waiting, message = "等待确认（$status）")
            ticket = json.obj("data")?.obj("members")?.string("service_ticket").orEmpty()
            if (ticket.isEmpty()) return Result(State.Waiting, message = "等待确认")
            session.cachedTicket = ticket
        }

        val infoUrl = "${endpoints.quarkPan}/account/info?st=${urlEncode(ticket)}&lw=scan"
        val infoRes = httpGet(infoUrl, quarkPanHeaders(), 15_000, session.cookies)
        var cookie = NetdiskCredentials.formatCookieMap(session.cookies)
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Quark, cookie)) {
            val mobileUrl = "${endpoints.quarkPan}/account/mobileinfo?pr=ucpro&fr=h5&st=${urlEncode(ticket)}"
            val mobile = parseJsonOrNull(httpGet(mobileUrl, quarkPanHeaders(), 12_000, session.cookies).body)
            val pus = mobile?.obj("data")?.string("__pus").orEmpty()
            if (pus.isNotEmpty()) session.cookies["__pus"] = pus
            cookie = NetdiskCredentials.formatCookieMap(session.cookies)
        }
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Quark, cookie)) throw IOException("夸克登录未返回有效 Cookie")

        // member 接口既校验会话，也会补上 __puus
        val memberUrl = "${endpoints.quarkDrive}/1/clouddrive/member?pr=ucpro&fr=pc&uc_param_str=&fetch_subscribe=true&_ch=home&fetch_identity=true"
        val memberHeaders = linkedMapOf("User-Agent" to DESKTOP_UA, "Referer" to "${endpoints.quarkPan}/", "Cookie" to cookie)
        val memberRes = httpGet(memberUrl, memberHeaders, 12_000, session.cookies)
        val finalCookie = NetdiskCredentials.formatCookieMap(session.cookies)
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Quark, finalCookie)) throw IOException("夸克登录 Cookie 不完整，请重试")

        val infoJson = parseJsonOrNull(infoRes.body)
        val memberJson = parseJsonOrNull(memberRes.body)
        val uid = infoJson?.obj("data")?.string("uid").orEmpty()
            .ifEmpty { memberJson?.obj("data")?.string("member_id").orEmpty() }
        val owner = if (uid.isNotEmpty()) "quark:uid:$uid" else NetdiskCredentials.deriveAccountId(NetdiskDrive.Quark, finalCookie)
        return Result(State.Confirmed, finalCookie, owner, "夸克网盘登录成功")
    }

    private fun quarkHeaders() = linkedMapOf(
        "User-Agent" to DESKTOP_UA,
        "Origin" to endpoints.quarkPan,
        "Referer" to "${endpoints.quarkPan}/",
        "Cache-Control" to "no-cache",
    )

    private fun quarkPanHeaders() = linkedMapOf(
        "User-Agent" to DESKTOP_UA,
        "Referer" to "${endpoints.quarkPan}/",
    )

    // ------------------------------------------------------------------------------ UC

    private suspend fun startUc(): QrSession {
        val now = System.currentTimeMillis()
        val url = "${endpoints.ucOpen}/cas/ajax/getTokenForQrcodeLogin?client_id=381&v=1.2&request_id=$now"
        val headers = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "Origin" to endpoints.ucDrive,
            "Referer" to "${endpoints.ucDrive}/",
        )
        val json = parseJson(httpGet(url, headers, 12_000, null).body)
        val status = json.int("status")
        if (status != 2000000) throw IOException("获取 UC 网盘二维码失败（status=$status）")
        val token = json.obj("data")?.obj("members")?.string("token").orEmpty()
        if (token.isEmpty()) throw IOException("UC 二维码 token 为空")
        val qr = "${endpoints.ucSu}/1_n0ZCv?uc_param_str=dsdnfrpfbivesscpgimibtbmnijblauputogpintnwktprchmt" +
            "&token=${urlEncode(token)}&client_id=381&uc_biz_str=S%3Acustom%7CC%3Atitlebar_fix"
        return QrSession(NetdiskDrive.Uc).apply {
            qrUrl = qr
            this.token = token
        }
    }

    private suspend fun pollUc(session: QrSession): Result {
        var ticket = session.cachedTicket
        if (ticket.isEmpty()) {
            val now = System.currentTimeMillis()
            val url = "${endpoints.ucOpen}/cas/ajax/getServiceTicketByQrcodeToken?client_id=381&v=1.2" +
                "&token=${urlEncode(session.token)}&request_id=$now"
            val headers = linkedMapOf(
                "User-Agent" to DESKTOP_UA,
                "Origin" to endpoints.ucDrive,
                "Referer" to "${endpoints.ucDrive}/",
            )
            val json = parseJson(httpGet(url, headers, 12_000, null).body)
            val status = json.int("status")
            if (status == 50004001) return Result(State.Waiting, message = "等待 UC App 扫码")
            if (status == 50004002) return expired("二维码已过期，请刷新")
            if (status != 2000000) return Result(State.Waiting, message = "等待确认")
            ticket = json.obj("data")?.obj("members")?.string("service_ticket").orEmpty()
            if (ticket.isEmpty()) return Result(State.Waiting, message = "等待确认")
            session.cachedTicket = ticket
        }

        val url = "${endpoints.ucDrive}/account/mobileinfo?pr=UCBrowser&fr=h5&st=${urlEncode(ticket)}"
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA, "Referer" to "${endpoints.ucDrive}/")
        val res = httpGet(url, headers, 15_000, session.cookies)
        val json = parseJsonOrNull(res.body)
        val data = json?.obj("data")
        val pus = data?.string("__pus").orEmpty()
        if (pus.isNotEmpty()) session.cookies["__pus"] = pus
        val cookie = NetdiskCredentials.formatCookieMap(session.cookies)
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Uc, cookie)) throw IOException("UC 登录未返回有效 __pus 凭据")
        val uid = data?.string("uid").orEmpty()
        val owner = if (uid.isNotEmpty()) "uc:uid:$uid" else NetdiskCredentials.deriveAccountId(NetdiskDrive.Uc, cookie)
        return Result(State.Confirmed, cookie, owner, "UC 网盘登录成功")
    }

    // ------------------------------------------------------------------------------ 百度

    private suspend fun startBaidu(): QrSession {
        val now = System.currentTimeMillis()
        val gid = UUID.randomUUID().toString().uppercase(Locale.ROOT)
        val cb = "tangram_guid_$now"
        val url = "${endpoints.baiduPassport}/v2/api/getqrcode?lp=pc&qrloginfrom=pc&gid=${urlEncode(gid)}" +
            "&callback=$cb&apiver=v3&tt=$now&tpl=netdisk&logPage=traceId:pc_loginv5_$now,logPage:loginv5&_=$now"
        val session = QrSession(NetdiskDrive.Baidu)
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA, "Referer" to "${endpoints.baiduPan}/")
        val json = parseJsonp(httpGet(url, headers, 12_000, session.cookies).body)
        val sign = json.string("sign")
        if (sign.isEmpty()) throw IOException("获取百度网盘二维码失败")
        val serverSec = json.long("time").takeIf { it > 0 } ?: (now / 1000L)
        session.token = sign
        session.extra = gid
        session.qrUrl = "${endpoints.baiduWappass}/wp/?qrlogin&t=$serverSec&error=0&sign=${urlEncode(sign)}" +
            "&cmd=login&lp=pc&adapter=3&qrloginfrom=pc"
        return session
    }

    private suspend fun pollBaidu(session: QrSession): Result {
        var ticket = session.cachedTicket
        if (ticket.isEmpty()) {
            val now = System.currentTimeMillis()
            val cb = "tangram_guid_$now"
            val url = "${endpoints.baiduPassport}/channel/unicast?channel_id=${urlEncode(session.token)}" +
                "&gid=${urlEncode(session.extra)}&tpl=netdisk&_sdkFrom=1&callback=$cb&apiver=v3&tt=$now&_=$now"
            val headers = linkedMapOf("User-Agent" to DESKTOP_UA, "Referer" to "${endpoints.baiduPan}/")
            val json = parseJsonp(httpGet(url, headers, 38_000, session.cookies).body)
            val errno = json.int("errno")
            if (errno == 1) return Result(State.Waiting, message = "等待百度网盘 App 扫码")
            if (errno != 0) return Result(State.Waiting, message = "等待确认")
            val channelRaw = json.string("channel_v")
            val channel = if (channelRaw.startsWith("{")) parseJsonOrNull(channelRaw) else json.obj("channel_v")
            if (channel == null) return Result(State.Waiting, message = "等待扫码")
            when (channel.int("status")) {
                1 -> return Result(State.Scanned, message = "已扫码，请在百度网盘 App 中确认登录")
                2 -> return expired("二维码已过期，请刷新")
                0 -> Unit
                else -> return Result(State.Waiting, message = "等待扫码")
            }
            ticket = channel.string("v")
            if (ticket.isEmpty()) return Result(State.Waiting, message = "等待确认")
            session.cachedTicket = ticket
        }

        val now = System.currentTimeMillis()
        val exchangeUrl = "${endpoints.baiduPassport}/v3/login/main/qrbdusslogin?v=$now&bduss=${urlEncode(ticket)}" +
            "&u=${urlEncode("${endpoints.baiduPan}/disk/home")}&loginVersion=v4&qrcode=1&tpl=netdisk&apiver=v3&tt=$now"
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA, "Referer" to "${endpoints.baiduPan}/")
        val exJson = parseJsonp(httpGet(exchangeUrl, headers, 15_000, session.cookies).body)
        val sess = exJson.obj("data")?.obj("session")
        if (sess != null) {
            putIfNotEmpty(session.cookies, "BDUSS", sess.string("bduss"))
            putIfNotEmpty(session.cookies, "STOKEN", sess.string("stoken"))
            putIfNotEmpty(session.cookies, "PTOKEN", sess.string("ptoken"))
        }

        val panHeaders = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "Referer" to "${endpoints.baiduPan}/",
            "Cookie" to NetdiskCredentials.formatCookieMap(session.cookies),
        )
        runCatching { httpGet("${endpoints.baiduPan}/disk/home", panHeaders, 10_000, session.cookies) }
        panHeaders["Cookie"] = NetdiskCredentials.formatCookieMap(session.cookies)
        val verifyRes = httpGet(
            "${endpoints.baiduPan}/rest/2.0/membership/user/info?method=query&clienttype=0&app_id=250528&web=1",
            panHeaders, 12_000, session.cookies,
        )
        val finalBduss = NetdiskCredentials.cookieValueIgnoreCase(session.cookies, "BDUSS")
        if (finalBduss.length < 12 || finalBduss == ticket) throw IOException("百度登录凭据未完成交换，请重试")

        val verify = parseJsonOrNull(verifyRes.body)
        var owner = ""
        if (verify != null) {
            val errno = verify.int("errno")
            val uk = verify.long("uk").takeIf { it > 0 } ?: verify.obj("user_info")?.long("uk") ?: 0L
            if (errno != 0 && uk <= 0L) throw IOException("百度账号状态校验未通过（errno=$errno）")
            if (uk > 0L) owner = "baidu:uk:$uk"
        }
        val finalCookie = NetdiskCredentials.formatCookieMap(session.cookies)
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Baidu, finalCookie)) throw IOException("百度网盘 Cookie 无效")
        if (owner.isEmpty()) owner = NetdiskCredentials.deriveAccountId(NetdiskDrive.Baidu, finalCookie)
        return Result(State.Confirmed, finalCookie, owner, "百度网盘登录成功")
    }

    // ------------------------------------------------------------------------------ 阿里云盘

    private suspend fun startAli(): QrSession {
        val now = System.currentTimeMillis()
        val url = "${endpoints.aliPassport}/newlogin/qrcode/generate.do?appName=aliyun_drive&fromSite=52" +
            "&appEntrance=web&_csrf_token=&isMobile=false&lang=zh_CN&returnUrl=&hsbegin=$now"
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA)
        val json = parseJson(httpGet(url, headers, 12_000, null).body)
        val data = json.obj("content")?.obj("data") ?: throw IOException("获取阿里云盘二维码失败")
        val codeContent = data.string("codeContent")
        val ck = data.string("ck")
        val t = data.string("t")
        if (codeContent.isEmpty() || ck.isEmpty()) throw IOException("阿里云盘二维码数据不完整")
        return QrSession(NetdiskDrive.Ali).apply {
            qrUrl = codeContent
            token = ck
            extra = t
        }
    }

    private suspend fun pollAli(session: QrSession): Result {
        val url = "${endpoints.aliPassport}/newlogin/qrcode/query.do?appName=aliyun_drive&fromSite=52&_bx-v=2.2.3"
        val form = "ck=${urlEncode(session.token)}&t=${urlEncode(session.extra)}" +
            "&appName=aliyun_drive&appEntrance=web&fromSite=52&isMobile=false&lang=zh_CN"
        val headers = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
        )
        val json = parseJson(httpPostForm(url, headers, form, 12_000).body)
        val data = json.obj("content")?.obj("data") ?: return Result(State.Waiting, message = "等待阿里云盘扫码")
        when (data.string("qrCodeStatus").uppercase(Locale.ROOT)) {
            "", "NEW" -> return Result(State.Waiting, message = "等待阿里云盘 App 扫码")
            "SCANED" -> return Result(State.Scanned, message = "已扫码，请在阿里云盘 App 中确认登录")
            "EXPIRED", "CANCELED" -> return expired("二维码已过期，请刷新")
            "CONFIRMED" -> Unit
            else -> return Result(State.Waiting, message = "等待确认")
        }
        val parsed = parseAliBizExt(data.string("bizExt")) ?: throw IOException("阿里云盘登录响应缺少 refreshToken")
        val credential = "ali_token=${parsed.first}"
        val owner = if (parsed.second.isNotEmpty()) "ali:uid:${parsed.second}" else NetdiskCredentials.deriveAccountId(NetdiskDrive.Ali, credential)
        return Result(State.Confirmed, credential, owner, "阿里云盘登录成功")
    }

    /** bizExt 是 Base64；中文昵称可能是 GBK，逐种编码试一遍再退回正则。 */
    private fun parseAliBizExt(base64: String): Pair<String, String>? {
        if (base64.isBlank()) return null
        val bytes = runCatching { base64.trim().decodeBase64()?.toByteArray() }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        for (name in listOf("GBK", "UTF-8", "ISO-8859-1")) {
            val text = runCatching { String(bytes, Charset.forName(name)) }.getOrNull() ?: continue
            val root = parseJsonOrNull(text) ?: continue
            val pds = root.obj("pds_login_result") ?: root
            val rt = pds.string("refreshToken").ifEmpty { pds.string("refresh_token") }
            val uid = pds.string("userId").ifEmpty { pds.string("user_id") }
            if (rt.isNotEmpty()) return rt to uid
        }
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val rt = extractJsonString(ascii, "refreshToken").ifEmpty { extractJsonString(ascii, "refresh_token") }
        if (rt.isEmpty()) return null
        val uid = extractJsonString(ascii, "userId").ifEmpty { extractJsonString(ascii, "user_id") }
        return rt to uid
    }

    private fun extractJsonString(text: String, key: String): String {
        val marker = "\"$key\""
        val at = text.indexOf(marker)
        if (at < 0) return ""
        val colon = text.indexOf(':', at + marker.length)
        if (colon < 0) return ""
        val start = text.indexOf('"', colon + 1)
        if (start < 0) return ""
        val end = text.indexOf('"', start + 1)
        if (end <= start) return ""
        return text.substring(start + 1, end).trim()
    }

    // ------------------------------------------------------------------------------ 115

    private suspend fun start115(): QrSession {
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA)
        val json = parseJson(httpGet("${endpoints.pan115}/api/1.0/web/1.0/token/", headers, 12_000, null).body)
        require115(json)
        val data = json.obj("data") ?: throw IOException("115 授权服务未返回会话数据")
        val qr = data.string("qrcode")
        val uid = data.string("uid")
        val time = data.string("time")
        val sign = data.string("sign")
        if (qr.isEmpty() || uid.isEmpty()) throw IOException("115 二维码数据不完整")
        return QrSession(NetdiskDrive.Pan115).apply {
            qrUrl = qr
            token = uid
            extra = "&time=${urlEncode(time)}&sign=${urlEncode(sign)}"
        }
    }

    private suspend fun poll115(session: QrSession): Result {
        val headers = linkedMapOf("User-Agent" to DESKTOP_UA)
        val url = "${endpoints.pan115}/get/status/?uid=${urlEncode(session.token)}${session.extra}"
        val json = parseJson(httpGet(url, headers, 35_000, null).body)
        require115(json)
        val data = json.obj("data")
        if ((data == null || data.isEmpty()) && json.int("code") == 0) return Result(State.Waiting, message = "等待 115 App 扫码")
        if (data == null) return Result(State.Waiting, message = "等待 115 App 扫码")
        when (data.int("status")) {
            -1, -2 -> return expired("本次授权已取消或过期，请刷新二维码")
            0 -> return Result(State.Waiting, message = "等待 115 App 扫码")
            1 -> return Result(State.Scanned, message = "已扫码，请在 115 App 中确认登录")
            2 -> Unit
            else -> throw IOException("115 返回了未知的扫码状态")
        }
        val loginHeaders = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "Content-Type" to "application/x-www-form-urlencoded",
        )
        val login = parseJson(
            httpPostForm("${endpoints.pan115}/app/1.0/web/1.0/login/qrcode/", loginHeaders, "account=${urlEncode(session.token)}", 12_000).body,
        )
        require115(login)
        val cookies = login.obj("data")?.obj("cookie") ?: throw IOException("115 尚未返回登录凭据")
        val jar = linkedMapOf(
            "UID" to cookies.string("UID"),
            "CID" to cookies.string("CID"),
            "SEID" to cookies.string("SEID"),
        )
        val kid = cookies.string("KID")
        if (kid.isNotEmpty()) jar["KID"] = kid
        if (jar.values.any { it.isEmpty() }) throw IOException("115 登录凭据不完整")
        return Result(State.Confirmed, NetdiskCredentials.formatCookieMap(jar), "", "115 网盘登录成功")
    }

    private fun require115(json: JsonObject) {
        val state = json["state"] as? JsonPrimitive
        val accepted = state?.booleanOrNull == true || state?.contentOrNull == "1"
        if (!accepted) throw IOException("115 授权服务未接受请求")
    }

    // ------------------------------------------------------------------------------ 123

    private suspend fun start123(): QrSession {
        val uuid = UUID.randomUUID().toString()
        val headers = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "loginuuid" to uuid,
            "app-version" to "3",
            "platform" to "web",
            "Referer" to "https://www.123pan.com/",
        )
        val json = parseJson(httpGet("${endpoints.pan123}/api/user/qr-code/generate", headers, 12_000, null).body)
        val data = require123(json)
        val uniId = data.string("uniID")
        val url = data.string("url")
        if (uniId.isEmpty() || url.isEmpty()) throw IOException("123 云盘二维码数据不完整")
        return QrSession(NetdiskDrive.Pan123).apply {
            qrUrl = "$url?env=production&uniID=${urlEncode(uniId)}&source=123pan&type=login"
            token = uniId
            extra = uuid
        }
    }

    private suspend fun poll123(session: QrSession): Result {
        val headers = linkedMapOf(
            "User-Agent" to DESKTOP_UA,
            "loginuuid" to session.extra,
            "app-version" to "3",
            "platform" to "web",
            "Referer" to "https://www.123pan.com/",
        )
        val json = parseJson(
            httpGet("${endpoints.pan123}/api/user/qr-code/result?uniID=${urlEncode(session.token)}", headers, 12_000, null).body,
        )
        if (json.int("code") == 200) return confirmed123(json.obj("data")?.string("token").orEmpty())
        val data = require123(json)
        return when (data.int("loginStatus")) {
            0 -> Result(State.Waiting, message = "等待 123 云盘 App 扫码")
            1 -> Result(State.Scanned, message = "已扫码，请在 123 云盘 App 中确认登录")
            2, 4 -> expired("本次授权已取消或过期，请刷新二维码")
            3 -> confirmed123(data.string("token"))
            else -> throw IOException("123 云盘返回了未知的扫码状态")
        }
    }

    private fun require123(json: JsonObject): JsonObject {
        if (json.int("code") != 0) throw IOException("123 云盘授权服务未接受请求")
        return json.obj("data") ?: throw IOException("123 云盘未返回会话数据")
    }

    private fun confirmed123(token: String): Result {
        if (token.isEmpty()) throw IOException("123 云盘尚未返回登录凭据")
        if (!NetdiskCredentials.isUsable(NetdiskDrive.Pan123, token)) throw IOException("123 云盘凭据无效")
        return Result(State.Confirmed, token, NetdiskCredentials.deriveAccountId(NetdiskDrive.Pan123, token), "123 云盘登录成功")
    }

    private fun expired(message: String) = Result(State.Expired, message = message)

    // ------------------------------------------------------------------------------ HTTP / JSON

    private class HttpResult(val code: Int, val body: String)

    private suspend fun httpGet(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        jar: MutableMap<String, String>?,
    ): HttpResult = request("GET", url, headers, timeoutMs, jar, null)

    private suspend fun httpPostForm(
        url: String,
        headers: Map<String, String>,
        form: String,
        timeoutMs: Int,
    ): HttpResult = request("POST", url, headers, timeoutMs, null, form)

    private suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String>,
        timeoutMs: Int,
        jar: MutableMap<String, String>?,
        form: String?,
    ): HttpResult {
        val builder = Request.Builder().url(url)
        headers.forEach { (k, v) -> builder.header(k, v) }
        if (jar != null && jar.isNotEmpty() && headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            builder.header("Cookie", NetdiskCredentials.formatCookieMap(jar))
        }
        if (form != null) builder.post(form.toRequestBody(FORM))
        val client = http.newBuilder()
            .cache(null)
            .followRedirects(false)
            .followSslRedirects(false)
            .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            .callTimeout((timeoutMs + 5_000).toLong(), TimeUnit.MILLISECONDS)
            .build()
        return suspendCancellableCoroutine { cont ->
            val call = client.newCall(builder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { res ->
                        collectCookies(res, jar)
                        val body = try {
                            res.body.string()
                        } catch (e: IOException) {
                            if (cont.isActive) cont.resumeWithException(e)
                            return
                        }
                        if (cont.isActive) cont.resume(HttpResult(res.code, body))
                    }
                }
            })
        }
    }

    private fun collectCookies(response: Response, jar: MutableMap<String, String>?) {
        if (jar == null) return
        for (raw in response.headers.values("Set-Cookie")) {
            val pair = raw.substringBefore(';').trim()
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = pair.substring(0, eq).trim()
            val value = pair.substring(eq + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) jar[key] = value
        }
    }

    private fun putIfNotEmpty(map: MutableMap<String, String>, key: String, value: String) {
        if (value.isNotBlank()) map[key] = value.trim()
    }

    private fun parseJson(body: String): JsonObject = try {
        json.parseToJsonElement(body.trim()).jsonObject
    } catch (e: Exception) {
        throw IOException("响应不是有效 JSON")
    }

    private fun parseJsonOrNull(body: String): JsonObject? = runCatching { json.parseToJsonElement(body.trim()).jsonObject }.getOrNull()

    /** 百度接口有时回 JSONP：`callback({...})`。 */
    private fun parseJsonp(body: String): JsonObject {
        val t = body.trim()
        if (t.startsWith("{")) return parseJson(t)
        val open = t.indexOf('(')
        val close = t.lastIndexOf(')')
        if (open >= 0 && close > open) return parseJson(t.substring(open + 1, close))
        throw IOException("无法解析 JSONP 响应")
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: -1

    private fun JsonObject.long(key: String): Long = (this[key] as? JsonPrimitive)?.longOrNull ?: 0L

    private companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        val FORM = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
        val json = Json { isLenient = true; ignoreUnknownKeys = true }

        fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8")
    }
}
