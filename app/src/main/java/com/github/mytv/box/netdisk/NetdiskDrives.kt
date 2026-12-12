package com.github.mytv.box.netdisk

/**
 * 支持的网盘（对齐 MarcoMovie 的「网盘与配置中心」）：
 * 前四个有完整扫码换票流程，115 / 123 有第一方扫码，其余用 Cookie / token 导入。
 *
 * [alias] 是各源里常见的线路名（夸父、优汐、嘟嘟、阿狸），[lineHint] 给用户看这个账号会影响哪些线路。
 * [cookieFiles] 是同步到爬虫目录时写的文件（各家用得最多的文件名），[jsonKey] 是 `pan_config.json` 里的键。
 */
enum class NetdiskDrive(
    val key: String,
    val title: String,
    val alias: String,
    val lineHint: String,
    val cookieHint: String,
    val cookieFiles: List<String>,
    val jsonKey: String,
) {
    Quark(
        "quark", "夸克网盘", "我的夸父", "对应线路：夸父 / 夸克4K",
        "夸克网页 Cookie，需包含 __pus 或 __puus",
        listOf("quark.txt", "quark_cookie.txt", ".quark"), "quark_cookie",
    ),
    Uc(
        "uc", "UC网盘", "我的优汐", "对应线路：优汐 / UC4K",
        "UC 网页 Cookie，需包含 __pus 或 __puus",
        listOf("uc.txt", "uc_cookie.txt", ".uc"), "uc_cookie",
    ),
    Baidu(
        "baidu", "百度网盘", "我的嘟嘟", "对应线路：嘟嘟 / 百度原画",
        "百度网页 Cookie，需包含 BDUSS",
        listOf("baidu.txt", "bd_cookie.txt", ".baidu"), "baidu_cookie",
    ),
    Ali(
        "ali", "阿里云盘", "我的阿狸", "对应线路：阿狸 / 阿里原画",
        "阿里云盘 refresh_token（也接受 ali_token=… 或整段 Cookie）",
        listOf("ali.txt", "ali_token.txt", "aliyundrive.txt", "token.txt"), "ali_token",
    ),
    Pan115(
        "115", "115网盘", "115网盘", "对应线路：115原画 / 115盘",
        "UID=…; CID=…; SEID=…（扫码后自动填）",
        listOf("115.txt", "115_cookie.txt", ".115"), "115_cookie",
    ),
    PikPak(
        "pikpak", "PikPak", "光鸭网盘", "对应线路：光鸭 / PikPak磁力",
        "PikPak 网页 Cookie 或 access_token",
        listOf("pikpak.txt", "guangya.txt", ".pikpak"), "pikpak_cookie",
    ),
    Thunder(
        "thunder", "迅雷网盘", "迅雷云盘", "对应线路：迅雷云盘 / 4K",
        "迅雷云盘 Cookie",
        listOf("thunder.txt", "xunlei.txt"), "thunder_cookie",
    ),
    Tianyi(
        "189", "天翼189", "天翼云盘", "对应线路：天翼189 / 原画",
        "天翼云盘 Cookie",
        listOf("189.txt", "tianyi.txt"), "189_cookie",
    ),
    Mobile(
        "139", "移动139", "移动云盘", "对应线路：移动云盘 / 和彩云",
        "移动云盘 Cookie",
        listOf("139.txt", "ydyun.txt"), "139_cookie",
    ),
    Pan123(
        "123", "123网盘", "123云盘", "对应线路：123云盘 / 直链",
        "123 云盘登录 token（扫码后自动填）",
        listOf("123.txt", "pan123.txt"), "123_cookie",
    ),
    ;

    /** 有没有第一方扫码登录；没有的只能填 Cookie。 */
    val qrLogin: Boolean get() = this == Quark || this == Uc || this == Baidu || this == Ali || this == Pan115 || this == Pan123

    companion object {
        /** 界面顺序与默认优先级（也是 MarcoMovie 的顺序）。 */
        val ordered: List<NetdiskDrive> = entries.toList()

        fun of(key: String?): NetdiskDrive? {
            val k = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.key == k }
        }

        /** 配置/线路名里出现的关键字 → 网盘；同步和线路排序时用。 */
        fun matchText(text: String?): NetdiskDrive? {
            val t = text?.lowercase().orEmpty()
            if (t.isBlank()) return null
            return when {
                t.contains("quark") || t.contains("夸克") || t.contains("夸父") -> Quark
                t.contains("ucpan") || t.contains("uc盘") || t.contains("优汐") || t.contains("uc4k") || t.contains("uc网盘") -> Uc
                t.contains("baidu") || t.contains("百度") || t.contains("嘟嘟") -> Baidu
                t.contains("aliyun") || t.contains("alipan") || t.contains("阿里") || t.contains("阿狸") -> Ali
                t.contains("pikpak") || t.contains("光鸭") -> PikPak
                t.contains("xunlei") || t.contains("thunder") || t.contains("迅雷") -> Thunder
                t.contains("189") || t.contains("天翼") || t.contains("tianyi") -> Tianyi
                t.contains("139") || t.contains("移动云盘") || t.contains("和彩云") -> Mobile
                t.contains("123pan") || t.contains("123云盘") || t.contains("123网盘") -> Pan123
                t.contains("115") -> Pan115
                else -> null
            }
        }
    }
}
