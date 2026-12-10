package com.github.mytv.box.tvbox.live

/**
 * 频道名归一化（规范 §6.5.1），把直播源频道名与 XMLTV 节目单对齐的唯一依据。
 *
 * 移植自 TVBoxOS-M3 `XmlTvParser.normalizeChannelName`（AGPL-3.0，github.com/peter-wins/TVBoxOS-M3），
 * 四步顺序不可交换：
 * 1. 去首尾空白（与 Java `String.trim()` 一致：只去 `<= U+0020` 的字符，全角空格不算）；
 * 2. 删除**所有** `-` 与半角空格；
 * 3. 命中 `^CCTV\d+(\+|K)?` 且其后是中文或结尾 → 只取 `CCTV…` 部分并大写（`CCTV-5+体育赛事` → `CCTV5+`）；
 * 4. 否则大写后以 `CCTV` 开头就返回大写形，不然返回**第 1 步的原样 trim 结果**（`北京 卫视` 仍是 `北京 卫视`）。
 *
 * 注意第 4 步对非 CCTV 名不删空格、不改大小写——匹配时两边都必须先过这个函数，不能直接 `equals`。
 */
object ChannelNames {
    private val CCTV_NAME = Regex("(?i)^(CCTV\\d+(?:\\+|K)?)(?:[\\u4e00-\\u9fa5].*|$)")

    fun normalize(name: String?): String {
        if (name == null) return ""
        val trimmed = name.trim { it <= ' ' }
        val compact = trimmed.replace("-", "").replace(" ", "")
        CCTV_NAME.matchEntire(compact)?.let { return it.groupValues[1].uppercase() }
        val upper = compact.uppercase()
        return if (upper.startsWith("CCTV")) upper else trimmed
    }

    /**
     * 频道的匹配键（规范 §6.5「XML 频道匹配键 = tvgId / tvgName / name」），按优先级排列、去重、去空：
     * 每项是 `原样 trim 值 → 归一化值`。
     */
    fun keys(channel: LiveChannel): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>(3)
        for (raw in listOf(channel.tvgId, channel.tvgName, channel.name)) {
            val trimmed = raw?.trim { it <= ' ' }.orEmpty()
            if (trimmed.isEmpty() || out.any { it.first == trimmed }) continue
            out += trimmed to normalize(trimmed)
        }
        return out
    }
}
