package com.github.mytv.box.tvbox.subtitle

import java.nio.charset.Charset

/**
 * 字幕（以及弹幕 XML）文本的编码识别。
 *
 * 顺序：
 * 1. BOM：UTF-32LE/BE → UTF-8 → UTF-16BE/LE → GB18030（`84 31 95 33`）；UTF-32 先于 UTF-16 判断，
 *    因为 UTF-32LE 的 BOM 以 UTF-16LE 的 BOM 开头；
 * 2. 无 BOM 的 UTF-16：前 4 KB 里奇（偶）数位上的 `0x00` 占比 ≥ 25%、另一侧 ≤ 5%（英文/时间轴为主的字幕很常见）；
 * 3. 严格 UTF-8 校验（拒绝超长编码、代理区、> U+10FFFF；末尾被截断的半个字符容忍，方便只传文件头）；
 * 4. GB18030 与 Big5 打分：两种解码各数一遍「常用汉字（简繁合集）+ 全角标点」命中数，
 *    减去解码错误（`U+FFFD`）与私用区字符数；Big5 严格高分才选 Big5，否则 GB18030。
 *
 * 第 4 步的「常用字计数」思路来自 TVBoxOS-M3 `CharsetUtils.java`（AGPL-3.0），
 * 这里去掉了 universalchardet 依赖，并给 Big5 补了繁体常用字、加了错误惩罚。
 * GB18030 是 GBK/GB2312 的超集，所以 GBK 文本一律报告为 GB18030。
 * 识别不出任何中文特征（例如纯 Latin-1 文本）时按规范兜底为 GB18030。
 */
object SubtitleCharset {

    /** 识别 [bytes] 的编码；永不抛异常，空数组返回 UTF-8。 */
    fun detect(bytes: ByteArray): Charset {
        bom(bytes)?.let { return it.charset }
        utf16WithoutBom(bytes)?.let { return it }
        if (isUtf8(bytes)) return Charsets.UTF_8
        return if (BIG5 != null && cjkScore(bytes, BIG5) > cjkScore(bytes, GB18030)) BIG5 else GB18030
    }

    /** 按 [detect] 的结果解码，BOM（含解码后残留的 `U+FEFF`）去掉。 */
    fun decode(bytes: ByteArray): String {
        val bom = bom(bytes)
        if (bom != null) return String(bytes, bom.length, bytes.size - bom.length, bom.charset).removePrefix(BOM_CHAR)
        return String(bytes, detect(bytes)).removePrefix(BOM_CHAR)
    }

    /** 转成不带 BOM 的 UTF-8；本来就是无 BOM 的 UTF-8 时原样返回同一个数组。 */
    fun toUtf8(bytes: ByteArray): ByteArray {
        if (bom(bytes) == null && utf16WithoutBom(bytes) == null && isUtf8(bytes)) return bytes
        return decode(bytes).toByteArray(Charsets.UTF_8)
    }

    // ---------------------------------------------------------------------------------------------

    internal class Bom(val charset: Charset, val length: Int)

    /** 识别开头的 BOM；对应字符集在当前运行时不可用时视为没有 BOM。 */
    internal fun bom(bytes: ByteArray): Bom? {
        fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        val b0 = at(0)
        val b1 = at(1)
        val b2 = at(2)
        val b3 = at(3)
        return when {
            b0 == 0xFF && b1 == 0xFE && b2 == 0 && b3 == 0 -> UTF_32LE?.let { Bom(it, 4) }
            b0 == 0 && b1 == 0 && b2 == 0xFE && b3 == 0xFF -> UTF_32BE?.let { Bom(it, 4) }
            b0 == 0xEF && b1 == 0xBB && b2 == 0xBF -> Bom(Charsets.UTF_8, 3)
            b0 == 0xFE && b1 == 0xFF -> Bom(Charsets.UTF_16BE, 2)
            b0 == 0xFF && b1 == 0xFE -> Bom(Charsets.UTF_16LE, 2)
            b0 == 0x84 && b1 == 0x31 && b2 == 0x95 && b3 == 0x33 -> GB18030_STRICT?.let { Bom(it, 4) }
            else -> null
        }
    }

    /**
     * 严格 UTF-8 校验（RFC 3629）。[allowTruncatedTail] 为 true 时，结尾处不完整但前缀合法的多字节序列算通过
     * （调用方常只给文件头的一段）。
     */
    internal fun isUtf8(bytes: ByteArray, from: Int = 0, to: Int = bytes.size, allowTruncatedTail: Boolean = true): Boolean {
        var i = from
        while (i < to) {
            val b = bytes[i].toInt() and 0xFF
            if (b < 0x80) {
                i++
                continue
            }
            val length: Int
            val secondMin: Int
            val secondMax: Int
            when (b) {
                in 0xC2..0xDF -> { length = 2; secondMin = 0x80; secondMax = 0xBF }
                0xE0 -> { length = 3; secondMin = 0xA0; secondMax = 0xBF } // 拒绝超长编码
                in 0xE1..0xEC, 0xEE, 0xEF -> { length = 3; secondMin = 0x80; secondMax = 0xBF }
                0xED -> { length = 3; secondMin = 0x80; secondMax = 0x9F } // 拒绝 UTF-16 代理区
                0xF0 -> { length = 4; secondMin = 0x90; secondMax = 0xBF }
                in 0xF1..0xF3 -> { length = 4; secondMin = 0x80; secondMax = 0xBF }
                0xF4 -> { length = 4; secondMin = 0x80; secondMax = 0x8F } // 不超过 U+10FFFF
                else -> return false
            }
            val available = minOf(length, to - i)
            for (k in 1 until available) {
                val c = bytes[i + k].toInt() and 0xFF
                val ok = if (k == 1) c in secondMin..secondMax else c in 0x80..0xBF
                if (!ok) return false
            }
            if (available < length) return allowTruncatedTail
            i += length
        }
        return true
    }

    private fun utf16WithoutBom(bytes: ByteArray): Charset? {
        val n = minOf(bytes.size, SAMPLE_UTF16) and 1.inv()
        if (n < 4) return null
        var evenZero = 0
        var oddZero = 0
        var i = 0
        while (i < n) {
            if (bytes[i].toInt() == 0) evenZero++
            if (bytes[i + 1].toInt() == 0) oddZero++
            i += 2
        }
        val pairs = n / 2
        return when {
            oddZero * 4 >= pairs && evenZero * 20 <= pairs -> Charsets.UTF_16LE
            evenZero * 4 >= pairs && oddZero * 20 <= pairs -> Charsets.UTF_16BE
            else -> null
        }
    }

    /** 常用字命中数 × 2 − (解码错误 + 私用区字符) × 3；只看前 64 KB。 */
    private fun cjkScore(bytes: ByteArray, charset: Charset): Int {
        val text = String(bytes, 0, minOf(bytes.size, SAMPLE_CJK), charset)
        var hits = 0
        var bad = 0
        for (c in text) {
            when {
                c in COMMON -> hits++
                c == '�' || c in ''..'' -> bad++
            }
        }
        return hits * 2 - bad * 3
    }

    private fun charsetOrNull(name: String): Charset? = try {
        Charset.forName(name)
    } catch (_: Exception) {
        null
    }

    private const val BOM_CHAR = "﻿"
    private const val SAMPLE_UTF16 = 4096
    private const val SAMPLE_CJK = 64 * 1024

    private val GB18030_STRICT: Charset? = charsetOrNull("GB18030")
    private val GB18030: Charset = GB18030_STRICT ?: charsetOrNull("GBK") ?: Charsets.UTF_8
    private val BIG5: Charset? = charsetOrNull("Big5") ?: charsetOrNull("Big5-HKSCS")
    private val UTF_32LE: Charset? = charsetOrNull("UTF-32LE")
    private val UTF_32BE: Charset? = charsetOrNull("UTF-32BE")

    /** 简体常用字。 */
    private const val COMMON_SIMPLIFIED =
        "的一是不了在人有我他这个们中来上大为和国地到以说时要就出会可也你对生能而子那得于着下自之年过发后作里用道行所" +
            "然家种事成方多经么去法学如都同现当没动面起看定天分还进好小部其些主样理心她本前开但因只从想实日者意无力它与长把" +
            "机十民第公此已工使情明性知全三又关点正业外将两高间由问很最重并物手应向头文体美相见被利什二等产或新己制身果加西" +
            "月话合回特代内信表化老给世位次度门任常先海通教儿原东声提立及比员解水名真论处走义各入几口认条平系气题活更别打女" +
            "变四神总何电数安少报才结反受目太量再感建务做接必场件计管期直命山金指克许统区保至形便空决展马科司五眼书非则听白" +
            "却界达光放强即像难且权思王象完设式色路记品住告类求据程北边死张该交规万取拉格望觉术领共确传师观清今切院让识候带" +
            "导争运笑飞风步改收根干造言联持组每车亲极林服快办议往元英士证近失转夫令准布始怎呢存未远叫台单影具罗字爱击流备连" +
            "调深商算质团集百需价花华城石级整府离况请技际约示复病息究线似官火断精满支视消越器容照须九增研写称八功吗包片史委" +
            "乎查轻易早曾除农找装广显吧阿李标谈吃图念六引历首医局突专费号尽另周较注语仅考落青随选列武红响虽推势参希古众构房" +
            "半节土投某案黑维划敌致陈律足态护七兴派孩验责营星够章音跟志底站严巴例防族供效续施留讲型料终答紧黄绝奇察母京段依" +
            "批群项故按河米围江织害斗双境客纪采举杀攻父苏密低朝友诉止细愿千值仍男钱破网热助倒育属坐帝限船脸职速刻乐否刚威毛" +
            "状率甚独球般普怕弹校苦创假久错承印晚兰试股拿脑预谁益阳若哪微尼继送急血惊伤素药适波夜省初喜卫源食险待述陆习置居" +
            "劳财环排福纳欢雷警获模充负云停木游龙树疑层冷洲冲射略范竟句室异激汉村哈策演简卡罪判担州静退既衣您宗积余痛检差富" +
            "灵协角占配征修皮挥胜降阶审沉坚善妈刘读啊超免压银买皇养伊怀执副乱抗犯追帮宣佛岁航优怪香著田铁控税左右份穿艺背阵" +
            "草脚概恶块顿敢守酒岛托央户烈洋哥索胡款靠评版宝座释景顾弟登货互付伯慢欧换闻危忙核暗姐介坏讨丽良序升监临亮露永呼" +
            "味野架域沙掉括鱼杂误湾吉减编楚肯测败屋跑梦散温困剑渐封救贵枪缺楼县尚毫移娘朋画班智亦耳恩短掌恐遗固席松秘谢吗呀"

    /** 上面各字的繁体（与简体相同的字也照抄，合进集合时自动去重）。 */
    private const val COMMON_TRADITIONAL =
        "的一是不了在人有我他這個們中來上大為和國地到以說時要就出會可也你對生能而子那得於著下自之年過發後作裡用道行所" +
            "然家種事成方多經麼去法學如都同現當沒動面起看定天分還進好小部其些主樣理心她本前開但因只從想實日者意無力它與長把" +
            "機十民第公此已工使情明性知全三又關點正業外將兩高間由問很最重並物手應向頭文體美相見被利什二等產或新己製身果加西" +
            "月話合回特代內信表化老給世位次度門任常先海通教兒原東聲提立及比員解水名真論處走義各入幾口認條平系氣題活更別打女" +
            "變四神總何電數安少報才結反受目太量再感建務做接必場件計管期直命山金指克許統區保至形便空決展馬科司五眼書非則聽白" +
            "卻界達光放強即像難且權思王象完設式色路記品住告類求據程北邊死張該交規萬取拉格望覺術領共確傳師觀清今切院讓識候帶" +
            "導爭運笑飛風步改收根幹造言聯持組每車親極林服快辦議往元英士證近失轉夫令準布始怎呢存未遠叫臺單影具羅字愛擊流備連" +
            "調深商算質團集百需價花華城石級整府離況請技際約示復病息究線似官火斷精滿支視消越器容照須九增研寫稱八功嗎包片史委" +
            "乎查輕易早曾除農找裝廣顯吧阿李標談吃圖念六引歷首醫局突專費號盡另周較注語僅考落青隨選列武紅響雖推勢參希古眾構房" +
            "半節土投某案黑維劃敵致陳律足態護七興派孩驗責營星夠章音跟志底站嚴巴例防族供效續施留講型料終答緊黃絕奇察母京段依" +
            "批群項故按河米圍江織害鬥雙境客紀採舉殺攻父蘇密低朝友訴止細願千值仍男錢破網熱助倒育屬坐帝限船臉職速刻樂否剛威毛" +
            "狀率甚獨球般普怕彈校苦創假久錯承印晚蘭試股拿腦預誰益陽若哪微尼繼送急血驚傷素藥適波夜省初喜衛源食險待述陸習置居" +
            "勞財環排福納歡雷警獲模充負雲停木遊龍樹疑層冷洲衝射略範竟句室異激漢村哈策演簡卡罪判擔州靜退既衣您宗積餘痛檢差富" +
            "靈協角佔配征修皮揮勝降階審沉堅善媽劉讀啊超免壓銀買皇養伊懷執副亂抗犯追幫宣佛歲航優怪香著田鐵控稅左右份穿藝背陣" +
            "草腳概惡塊頓敢守酒島託央戶烈洋哥索胡款靠評版寶座釋景顧弟登貨互付伯慢歐換聞危忙核暗姐介壞討麗良序升監臨亮露永呼" +
            "味野架域沙掉括魚雜誤灣吉減編楚肯測敗屋跑夢散溫困劍漸封救貴槍缺樓縣尚毫移娘朋畫班智亦耳恩短掌恐遺固席鬆祕謝嗎呀"

    /** 全角标点：两种编码里正确解码时都会大量出现。 */
    private const val COMMON_PUNCTUATION = "，。！？：；、“”‘’（）《》…—「」『』"

    private val COMMON: Set<Char> = (COMMON_SIMPLIFIED + COMMON_TRADITIONAL + COMMON_PUNCTUATION).toHashSet()
}
