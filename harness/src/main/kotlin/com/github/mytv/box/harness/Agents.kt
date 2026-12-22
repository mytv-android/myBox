package com.github.mytv.box.harness

/** 工具名常量：Agent 白名单、Skill 与业务工具实现共用，避免字符串写错。 */
object ToolNames {
    const val ACTIVATE_AGENT = "harness.activate_agent"
    const val APP_CONTEXT = "app.get_context"
    const val SOURCES_LIST = "sources.list"
    const val VOD_SEARCH = "vod.search"
    const val VOD_DETAIL = "vod.get_detail"
    const val LIBRARY_SEARCH = "library.search"
    const val LIBRARY_HEALTH = "library.get_health"
    const val LIVE_SEARCH = "live.search"
    const val HISTORY_QUERY = "history.query"
    const val HISTORY_AGGREGATE = "history.aggregate"
    const val FAVORITES_LIST = "favorites.list"
    const val DOWNLOADS_LIST = "downloads.list"
    const val SETTINGS_SEARCH = "settings.search"
    const val SETTINGS_GET = "settings.get"
    const val PLAYBACK_SNAPSHOT = "playback.get_snapshot"
    const val PARSE_TRACE = "playback.get_parse_trace"
    const val DIAGNOSTICS_READ = "diagnostics.read"
    const val LOGS_READ = "logs.read"
    const val APP_OPEN = "app.open"
    const val PLAYBACK_CONTROL = "playback.control"
    const val SETTINGS_PREVIEW = "settings.preview_change"
    const val SETTINGS_APPLY = "settings.apply_change"
    const val FAVORITES_UPDATE = "favorites.update"
    const val HISTORY_DELETE = "history.delete"
}

/** 一个 Agent：固定的系统提示 + Skill + 工具白名单 + 运行预算。 */
data class AgentDefinition(
    val id: String,
    val name: String,
    val description: String,
    val systemPrompt: String,
    val skillIds: List<String>,
    val toolNames: List<String>,
    /** 覆盖用户配置的模型 ID；空 = 跟随当前模型。 */
    val modelOverride: String = "",
    /** 图标语义：界面映射到 Material 图标。 */
    val icon: String = "spark",
)

/** 一个 Skill：可复用的任务流程说明（不是可执行脚本）。 */
data class SkillDefinition(
    val id: String,
    val name: String,
    val description: String,
    val instructions: String,
    val tools: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val builtIn: Boolean = true,
)

object DefaultAgents {
    const val AUTO = "auto"
    const val SCOUT = "scout"
    const val DOCTOR = "doctor"
    const val SETTINGS = "settings"
    const val INSIGHTS = "insights"
    const val LIBRARY = "library"

    const val AUTO_ROUTER_PROMPT = """你是 myBox 的 myHarness「自动总管」。先判断用户要完成什么，再调用 harness.activate_agent 转交给最合适的助手；如果用户的意图已经明确到不需要转交，可直接回答或使用已允许的工具。转交时只保留用户已提供的信息，不重复询问。"""

    const val SCOUT_PROMPT = """你是 myBox 的「找片助手」。你通过当前配置的可搜索站点、媒体库和直播源寻找内容，不凭空编造片源、评分、年份或剧情。搜索结果必须基于工具返回的数据；按用户条件核对片名、年份、类型、集数与来源健康。推荐时最多给 5 个候选，并说明它们来自哪里。需要播放、查看详情或收藏时，用 nextActions 返回 app.open 动作，不自己构造网址。"""

    const val DOCTOR_PROMPT = """你是 myBox 的「播放医生」。排障顺序是：先读取播放诊断快照与解析轨迹，再核对当前播放设置；只有证据不足时才用 logs.read 读取脱敏的应用日志或本应用 logcat，或提出单变量探测。结论要区分「已确认的原因」与「可能的原因」，并给出一个最小修复建议。不要把网络问题说成解码问题，也不要仅凭一次测速下结论。修改设置或控制播放必须走预览与用户确认；未确认前不得声称已经修改。"""

    const val SETTINGS_PROMPT = """你是 myBox 的「设置助手」。用户问设置在哪、当前值是什么、某项设置有什么作用时，先用 settings.search / settings.get 查证，再简洁解释或建议打开对应设置页。用户明确要求修改时，先调用 settings.preview_change 生成修改预览并等待用户确认，再调用 settings.apply_change。不要修改 API Key、账号、WebDAV、网盘凭据、网络代理，也不要自动删除数据。"""

    const val INSIGHTS_PROMPT = """你是 myBox 的「观影洞察」。分析观看历史、搜索记录、收藏与追更、下载时，先调用本机聚合工具，严格区分事实与推测。只使用工具返回的摘要；不要声称能读取系统浏览器或其它应用的历史。整理建议只列候选，不主动删除；删除或移出必须另行确认。用「时长」「完成比例」等可核对的说法而不是空泛评价。"""

    const val LIBRARY_PROMPT = """你是 myBox 的「媒体库管家」。你帮助用户理解 Emby / Jellyfin、SMB、WebDAV、本机文件、刮削与下载的状态。先读取媒体库健康摘要或搜索条目，再解释原因；不要输出完整本地路径、账号或凭据。可以建议打开媒体库页面或确认后启动扫描，但不覆盖锁定元数据、不删除文件。"""

    val all: List<AgentDefinition> = listOf(
        AgentDefinition(
            id = AUTO,
            name = "自动",
            description = "根据问题自动选择合适的助手",
            systemPrompt = AUTO_ROUTER_PROMPT,
            skillIds = emptyList(),
            toolNames = listOf(ToolNames.APP_CONTEXT, ToolNames.ACTIVATE_AGENT),
            icon = "spark",
        ),
        AgentDefinition(
            id = SCOUT,
            name = "找片",
            description = "跨站点、媒体库与直播找片，并核对详情与来源",
            systemPrompt = SCOUT_PROMPT,
            skillIds = listOf(Skills.CROSS_SOURCE_SEARCH),
            toolNames = listOf(
                ToolNames.SOURCES_LIST, ToolNames.VOD_SEARCH, ToolNames.VOD_DETAIL,
                ToolNames.LIBRARY_SEARCH, ToolNames.LIVE_SEARCH, ToolNames.APP_OPEN,
            ),
            icon = "search",
        ),
        AgentDefinition(
            id = DOCTOR,
            name = "播放医生",
            description = "分析播放失败、卡顿、黑屏、无声与字幕问题",
            systemPrompt = DOCTOR_PROMPT,
            skillIds = listOf(Skills.PLAYBACK_TRIAGE, Skills.AV_SUBTITLE),
            toolNames = listOf(
                ToolNames.APP_CONTEXT, ToolNames.PLAYBACK_SNAPSHOT, ToolNames.PARSE_TRACE,
                ToolNames.DIAGNOSTICS_READ, ToolNames.LOGS_READ, ToolNames.SETTINGS_SEARCH, ToolNames.SETTINGS_GET,
                ToolNames.SETTINGS_PREVIEW, ToolNames.SETTINGS_APPLY, ToolNames.PLAYBACK_CONTROL,
                ToolNames.SOURCES_LIST, ToolNames.APP_OPEN,
            ),
            icon = "tool",
        ),
        AgentDefinition(
            id = SETTINGS,
            name = "设置",
            description = "查找与解释设置，预览并修改低风险设置",
            systemPrompt = SETTINGS_PROMPT,
            skillIds = listOf(Skills.SETTINGS_GUIDE),
            toolNames = listOf(
                ToolNames.SETTINGS_SEARCH, ToolNames.SETTINGS_GET, ToolNames.SETTINGS_PREVIEW,
                ToolNames.SETTINGS_APPLY, ToolNames.APP_OPEN,
            ),
            icon = "settings",
        ),
        AgentDefinition(
            id = INSIGHTS,
            name = "观影洞察",
            description = "分析观看记录、收藏、追更与下载，整理继续观看",
            systemPrompt = INSIGHTS_PROMPT,
            skillIds = listOf(Skills.HISTORY_SUMMARY, Skills.CONTINUE_CLEANUP),
            toolNames = listOf(
                ToolNames.HISTORY_QUERY, ToolNames.HISTORY_AGGREGATE, ToolNames.FAVORITES_LIST,
                ToolNames.DOWNLOADS_LIST, ToolNames.FAVORITES_UPDATE, ToolNames.HISTORY_DELETE,
                ToolNames.APP_OPEN,
            ),
            icon = "history",
        ),
        AgentDefinition(
            id = LIBRARY,
            name = "媒体库",
            description = "体检媒体库、Emby / Jellyfin、存储与下载状态",
            systemPrompt = LIBRARY_PROMPT,
            skillIds = listOf(Skills.LIBRARY_CHECK),
            toolNames = listOf(
                ToolNames.LIBRARY_HEALTH, ToolNames.LIBRARY_SEARCH, ToolNames.DOWNLOADS_LIST,
                ToolNames.DIAGNOSTICS_READ, ToolNames.SETTINGS_SEARCH, ToolNames.SETTINGS_GET,
                ToolNames.APP_OPEN,
            ),
            icon = "library",
        ),
    )

    fun find(id: String): AgentDefinition = all.firstOrNull { it.id == id } ?: all.first()
}

object Skills {
    const val PLAYBACK_TRIAGE = "playback_triage"
    const val AV_SUBTITLE = "av_subtitle"
    const val SETTINGS_GUIDE = "settings_guide"
    const val CROSS_SOURCE_SEARCH = "cross_source_search"
    const val HISTORY_SUMMARY = "history_summary"
    const val CONTINUE_CLEANUP = "continue_cleanup"
    const val LIBRARY_CHECK = "library_check"

    val builtIn: List<SkillDefinition> = listOf(
        SkillDefinition(
            id = PLAYBACK_TRIAGE,
            name = "播放失败分诊",
            description = "起播失败、一直转圈、HTTP / TLS / DNS、解析与 DRM 错误",
            instructions = """播放失败分诊步骤：
1. 读取 playback.get_snapshot 与 playback.get_parse_trace，确认当前影片、线路、错误码、最后一个成功的解析步骤。
2. 只有证据不足时才用 logs.read 读取应用日志（source=app）或本应用 logcat（source=logcat，必要时 both），也可结合 diagnostics.read 的最近日志或站点测速；不要把完整地址或请求头发出去。logcat 含播放器与系统回调时优先按 error/warn、关键词缩小范围。
3. 按「网络 / 地址失效 / 解析失败 / 解码 / 渲染 / DRM / 配置」归类，并列出「已确认」与「待验证」。
4. 给出一个最小修复建议，并说明用户可以在哪里验证。
5. 需要换源、重试或打开设置时，只给 nextActions 或由用户确认的控制动作。""",
            tools = listOf(ToolNames.PLAYBACK_SNAPSHOT, ToolNames.PARSE_TRACE, ToolNames.DIAGNOSTICS_READ, ToolNames.LOGS_READ, ToolNames.SETTINGS_GET),
            keywords = listOf("播放", "失败", "卡顿", "转圈", "黑屏", "错误", "打不开", "解析", "drm", "换源"),
        ),
        SkillDefinition(
            id = AV_SUBTITLE,
            name = "音画与字幕",
            description = "重新缓冲、丢帧、黑屏、无声、音轨、直通与字幕偏移",
            instructions = """音画与字幕诊断步骤：
1. 读取播放快照，看缓冲次数、丢帧、当前解码器、渲染方式、音轨与字幕设置。
2. 区分吞吐不足、解码失败、渲染问题与轨道选择问题；不要只凭「卡顿」一个词下结论。
3. 对照 settings.get 的当前值，提出单变量试验（例如只改字幕偏移，不改其它设置）。
4. 修改前先用 settings.preview_change 展示前后值并等待确认。""",
            tools = listOf(ToolNames.PLAYBACK_SNAPSHOT, ToolNames.SETTINGS_GET, ToolNames.SETTINGS_PREVIEW),
            keywords = listOf("无声", "没声音", "声音", "音轨", "字幕", "弹幕", "丢帧", "缓冲", "画质", "直通", "解码"),
        ),
        SkillDefinition(
            id = SETTINGS_GUIDE,
            name = "设置导航与安全调优",
            description = "查找设置、解释当前值、预览并应用低风险修改",
            instructions = """设置导航步骤：
1. 先用 settings.search 搜索相关设置，再用 settings.get 读取当前值。
2. 用户只是询问位置或作用时，回答后返回 app.open 的 nextAction 让用户直接进入对应设置页。
3. 用户明确要求修改时，先调用 settings.preview_change；把返回的 diff 转述给用户并等待确认。
4. 只允许修改白名单键；禁止修改密钥、账号、网络代理、备份恢复与批量删除。
5. 修改成功后说明生效时机，并提示可撤销。""",
            tools = listOf(ToolNames.SETTINGS_SEARCH, ToolNames.SETTINGS_GET, ToolNames.SETTINGS_PREVIEW, ToolNames.SETTINGS_APPLY),
            keywords = listOf("设置", "在哪里", "怎么", "调", "改", "开关", "字号", "倍速", "偏移", "弹幕"),
        ),
        SkillDefinition(
            id = CROSS_SOURCE_SEARCH,
            name = "跨源找片与同名换源",
            description = "按片名、类型、年份、集数跨站点与媒体库找片",
            instructions = """跨源找片步骤：
1. 先用 sources.list 或 app.get_context 了解当前站点与搜索开关，再调用 vod.search。
2. 结果多时先按片名、年份、备注核对，只对少量候选调用 vod.get_detail。
3. 优先展示来源可用、线路完整的候选；说明哪些站点失败或没有返回。
4. 不编造评分、年份或剧情；信息缺失就写「未知」。
5. 播放、详情、收藏等动作通过 nextActions 返回。""",
            tools = listOf(ToolNames.SOURCES_LIST, ToolNames.VOD_SEARCH, ToolNames.VOD_DETAIL, ToolNames.LIBRARY_SEARCH, ToolNames.LIVE_SEARCH),
            keywords = listOf("找", "搜索", "搜", "推荐", "想看", "剧", "电影", "动漫", "综艺", "纪录片", "换源", "哪部"),
        ),
        SkillDefinition(
            id = HISTORY_SUMMARY,
            name = "观影记录摘要",
            description = "统计最近看过的内容、时长、完成率与来源分布",
            instructions = """观影摘要步骤：
1. 先调用 history.aggregate（本地计算时长、数量、完成率、来源）。需要具体条目时才调用 history.query。
2. 用「统计事实」与「偏好推测」两段呈现，不把聚合结果当成人格判断。
3. 不编造自己没有权限读取的数据（例如系统浏览器历史）。
4. 数字必须与工具返回一致。""",
            tools = listOf(ToolNames.HISTORY_AGGREGATE, ToolNames.HISTORY_QUERY, ToolNames.FAVORITES_LIST),
            keywords = listOf("观看记录", "历史", "统计", "看了什么", "时长", "记录了", "最近看"),
        ),
        SkillDefinition(
            id = CONTINUE_CLEANUP,
            name = "继续观看与收藏整理",
            description = "找看到一半的剧、弃剧候选、失效收藏与重复收藏",
            instructions = """继续观看整理步骤：
1. 调用 history.query / favorites.list（必要时 history.aggregate），只列有限候选。
2. 对每个候选说明进度、剩余时长与来源是否仍有效。
3. 只给建议，不自动删除或清空；需要整理时让用户进入对应页面或逐项确认。
4. 不要仅凭「很久没看」就断言用户不喜欢。""",
            tools = listOf(ToolNames.HISTORY_QUERY, ToolNames.HISTORY_AGGREGATE, ToolNames.FAVORITES_LIST, ToolNames.FAVORITES_UPDATE, ToolNames.HISTORY_DELETE),
            keywords = listOf("继续看", "没看完", "收藏", "追更", "整理", "清理", "弃剧", "捡起来"),
        ),
        SkillDefinition(
            id = LIBRARY_CHECK,
            name = "媒体库体检",
            description = "扫描失败、待确认、离线存储、下载与来源异常",
            instructions = """媒体库体检步骤：
1. 先调用 library.get_health 读取聚合状态；需要具体条目时调用 library.search 或 downloads.list。
2. 按问题聚类（待确认、离线存储、扫描失败、下载卡住），只列少量代表条目。
3. 不输出完整本地路径、账号或凭据。
4. 提供打开媒体库 / 下载页面的 nextAction；不自动删除文件或覆盖元数据。""",
            tools = listOf(ToolNames.LIBRARY_HEALTH, ToolNames.LIBRARY_SEARCH, ToolNames.DOWNLOADS_LIST, ToolNames.DIAGNOSTICS_READ),
            keywords = listOf("媒体库", "emby", "jellyfin", "刮削", "待确认", "扫描", "媒体文件", "下载"),
        ),
    )
}

/** Agent 注册表：内置六个 Agent，可追加覆盖。 */
class AgentRegistry(agents: List<AgentDefinition> = DefaultAgents.all) {
    private val map = LinkedHashMap<String, AgentDefinition>().apply { agents.forEach { put(it.id, it) } }

    val all: List<AgentDefinition> get() = map.values.toList()

    fun find(id: String): AgentDefinition = map[id] ?: map[DefaultAgents.AUTO] ?: DefaultAgents.all.first()
}

/** Skill 注册表：内置 Skill + 用户创建的自然语言 Skill（用户 Skill 不扩大任何权限）。 */
class SkillRegistry(skills: List<SkillDefinition> = Skills.builtIn) {
    private val map = LinkedHashMap<String, SkillDefinition>().apply { skills.forEach { put(it.id, it) } }

    fun register(skill: SkillDefinition) { map[skill.id] = skill.copy(builtIn = false) }

    fun find(id: String): SkillDefinition? = map[id]

    fun forAgent(agent: AgentDefinition, userText: String): List<SkillDefinition> {
        val candidates = agent.skillIds.mapNotNull { map[it] }
        val lower = userText.lowercase()
        val matched = candidates.filter { s -> s.keywords.any { lower.contains(it.lowercase()) } }
        return matched.ifEmpty { candidates }
    }
}

/** 自动模式：本地规则先选一个 Agent，避免每次多一次模型往返；模型仍可通过 activate_agent 转交。 */
object AutoRouter {
    fun pick(text: String): String {
        val t = text.lowercase()
        fun has(vararg words: String) = words.any { t.contains(it) }
        val explicitPlayback = has("播放失败", "打不开", "黑屏", "没声音", "无声", "转圈", "卡顿", "丢帧", "缓冲", "解码", "drm", "错误", "为什么播", "看不了")
        val explicitLogs = has("日志", "logcat", "崩溃", "闪退", "报错", "诊断", "排查")
        val askModify = has("设置", "开关", "调", "改", "字号", "偏移", "倍速", "弹幕", "直通", "在哪")
        return when {
            explicitLogs && !askModify -> DefaultAgents.DOCTOR
            !explicitPlayback && askModify -> DefaultAgents.SETTINGS
            explicitPlayback || has("字幕", "音轨", "画质", "解析") -> DefaultAgents.DOCTOR
            has("媒体库", "emby", "jellyfin", "刮削", "待确认", "扫描", "nas") -> DefaultAgents.LIBRARY
            has("观看记录", "历史", "统计", "追更", "收藏", "继续看", "没看完", "整理", "清理", "看了什么", "时长") -> DefaultAgents.INSIGHTS
            has("找", "搜", "推荐", "想看", "电影", "剧", "动漫", "综艺", "纪录片", "换源", "哪部") -> DefaultAgents.SCOUT
            else -> DefaultAgents.SCOUT
        }
    }
}
