package com.github.mytv.box.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SettingsRemote
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.navigation3.runtime.NavKey
import com.github.mytv.box.component.RuntimeComponent
import com.github.mytv.box.data.AppNetwork
import com.github.mytv.box.data.AspectMode
import com.github.mytv.box.data.ColorSource
import com.github.mytv.box.data.DEFAULT_VIDEO_TAG_URL
import com.github.mytv.box.data.DanmakuArea
import com.github.mytv.box.data.DecoderMode
import com.github.mytv.box.data.DiscoverProvider
import com.github.mytv.box.data.ExternalPlayer
import com.github.mytv.box.data.GithubMirror
import com.github.mytv.box.data.HomeRec
import com.github.mytv.box.data.LayoutMode
import com.github.mytv.box.data.LiveKernel
import com.github.mytv.box.data.AutoChangeMode
import com.github.mytv.box.data.LocalFileAccess
import com.github.mytv.box.data.PaletteChoice
import com.github.mytv.box.data.PlaybackKernel
import com.github.mytv.box.data.ProxyMode
import com.github.mytv.box.data.RenderMode
import com.github.mytv.box.data.ThemeMode
import com.github.mytv.box.data.UiScale
import com.github.mytv.box.data.UpdateChannel
import com.github.mytv.box.data.VideoTagSize
import com.github.mytv.box.data.VideoTagStyle
import com.github.mytv.box.diag.AppLog
import com.github.mytv.box.tvbox.Doh
import com.github.mytv.box.tvbox.net.TvBoxNetwork
import com.github.mytv.box.ui.feedback.AppLogRoute
import com.github.mytv.box.ui.library.LibrarySettingsRoute
import com.github.mytv.box.ui.mine.SOURCE_URL
import com.github.mytv.box.ui.navigation.DownloadsRoute
import com.github.mytv.box.ui.navigation.FeedbackRoute
import com.github.mytv.box.ui.navigation.LicensesRoute
import com.github.mytv.box.ui.navigation.LibraryRoute
import com.github.mytv.box.ui.navigation.LocalDataRoute
import com.github.mytv.box.ui.navigation.NetdiskRoute
import com.github.mytv.box.ui.navigation.SourcesRoute
import com.github.mytv.box.ui.navigation.SyncRoute
import com.github.mytv.box.ui.navigation.TvNavigationRoute
import com.github.mytv.box.ui.remote.NearbyTvsRoute
import com.github.mytv.box.ui.remote.ReceivedLogRoute
import com.github.mytv.box.ui.remote.RemoteManageRoute
import com.github.mytv.box.ui.theme.systemColorAvailable
import com.github.mytv.box.ui.vod.StorageAccess
import com.github.mytv.box.ui.vod.storageAccessSummary
import kotlin.math.abs
import kotlin.math.roundToInt

/** 设置项要用到的界面能力：跳转、弹对话框、提示。 */
class SettingsEnv(
    val vm: SettingsViewModel,
    val context: Context,
    val tv: Boolean,
    val open: (NavKey) -> Unit,
    val storage: StorageAccess,
    val showDialog: (SettingsDialog) -> Unit,
)

/** 设置页上的对话框。 */
sealed interface SettingsDialog {
    data class Choice(val item: ChoiceItem) : SettingsDialog
    data class Text(val item: TextItem) : SettingsDialog
    data class ConfirmReset(val group: SettingsGroup) : SettingsDialog
    data object SitePlayers : SettingsDialog
    /** 切换更新通道前的警示（设计稿 S22）。 */
    data class ChannelSwitch(val target: UpdateChannel) : SettingsDialog
    data object AddLive : SettingsDialog
    data class ConfirmClear(val entry: StorageEntry) : SettingsDialog
    data class Component(val component: RuntimeComponent) : SettingsDialog
}

/**
 * 按当前状态生成某一组的设置项。纯函数式：状态一变整组重建，摘要和当前值自然跟着变。
 * 预览类的 [CustomItem] 内容在 SettingsWidgets.kt。
 */
class SettingsItems(private val ui: SettingsUiState, private val env: SettingsEnv) {
    private val vm get() = env.vm
    private val app get() = ui.app
    private val player get() = ui.player

    fun of(group: SettingsGroup): List<SettingNode> = when (group) {
        SettingsGroup.Sources -> sources()
        SettingsGroup.Playback -> playback()
        SettingsGroup.VideoTags -> videoTags()
        SettingsGroup.Parse -> parse()
        SettingsGroup.Live -> live()
        SettingsGroup.Subtitle -> subtitle()
        SettingsGroup.Network -> network()
        SettingsGroup.Appearance -> appearance()
        SettingsGroup.Search -> search()
        SettingsGroup.Library -> library()
        SettingsGroup.Data -> data()
        SettingsGroup.About -> about()
    } + reset(group)

    private fun library(): List<SettingNode> = listOf(
        ActionItem(
            "library.open", "打开影视库", "Emby / Jellyfin、NAS 和本机视频，以及刮削出的海报墙",
            icon = Icons.Rounded.VideoLibrary, keywords = "媒体库 影视库 Emby Jellyfin NAS 网盘 海报墙",
        ) { env.open(LibraryRoute) },
        ActionItem(
            "library.scrape", "刮削设置", "识别规则、TMDB 密钥、豆瓣 / Bangumi 来源和 NFO 写回",
            icon = Icons.Rounded.MovieFilter,
            keywords = "媒体库 影视库 刮削 TMDB 豆瓣 Bangumi 识别 NFO 密钥",
        ) { env.open(LibrarySettingsRoute) },
    )

    // 影视库只有入口，没有能在这里恢复的设置
    private fun reset(group: SettingsGroup): List<SettingNode> = if (group == SettingsGroup.Library) emptyList() else listOf(
        ActionItem(
            "${group.id}.reset", "恢复本组默认", "只恢复「${group.title}」里的设置，其它分组不受影响",
            icon = Icons.Rounded.RestartAlt, navigates = false, destructive = true, keywords = "重置 恢复默认",
        ) { env.showDialog(SettingsDialog.ConfirmReset(group)) },
    )

    // ---------------------------------------------------------------- 源与配置

    private fun sources(): List<SettingNode> {
        val ready = ui.config as? com.github.mytv.box.data.ConfigState.Ready
        val snap = ui.snapshot
        val lines = ready?.lines.orEmpty()
        val sub = ui.subscription
        return buildList {
            add(SettingSection("sources.vod", "点播配置"))
            add(
                ActionItem(
                    "sources.config", "配置地址",
                    if (snap.configName == null) "添加 TVBox 配置后才有点播" else "添加、切换配置和多仓线路",
                    value = snap.configName ?: "未添加", icon = Icons.Rounded.Inventory2,
                    keywords = "api_url home_api 配置 切换 订阅 多仓",
                ) { env.open(SourcesRoute) },
            )
            add(
                ActionItem(
                    "sources.storage", "存储权限",
                    env.storage.manualHint
                        ?: "网盘站点的登录信息、本机的 jar / py 爬虫和本机配置都要读写共享存储；没有权限时网盘站点不显示选集",
                    value = storageAccessSummary(env.storage), icon = Icons.Rounded.FolderOpen, navigates = !env.storage.complete,
                    keywords = "权限 授权 所有文件访问 读写 文件 本地 应用信息 storage permission",
                ) { if (env.storage.complete) env.context.startActivity(LocalFileAccess.appDetailsIntent(env.context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) else env.storage.request() },
            )
            add(SettingSection("sources.netdisk", "网盘账号"))
            add(
                ActionItem(
                    "sources.netdisk.center", "网盘与配置中心",
                    "夸克、UC、百度、阿里云盘、115、PikPak、迅雷、天翼、移动、123 的扫码登录与 Cookie，登录后可同步到全部源",
                    value = runCatching { vm.container.netdisk.state.value.loggedIn.size }.getOrNull()
                        ?.let { if (it > 0) "$it/10 已登录" else "未登录" },
                    icon = Icons.Rounded.CloudSync,
                    keywords = "网盘 夸克 夸父 UC 优汐 百度 嘟嘟 阿里 阿狸 115 PikPak 光鸭 迅雷 天翼 189 移动 139 123 Cookie 扫码 登录",
                ) { env.open(NetdiskRoute) },
            )
            // 分享出去（设计稿 S23）：发的是订阅地址（多仓时是整个仓库），本机文件发不出去
            val shareUrl = (sub?.url ?: ready?.url)?.takeIf { it.startsWith("http", ignoreCase = true) }
            if (shareUrl != null) {
                add(
                    ActionItem(
                        "sources.share", "分享配置地址", "把正在用的配置地址发给朋友，对方用 myBox 打开就能添加",
                        value = null, icon = Icons.Rounded.Share, navigates = false, keywords = "分享 发送 配置 地址 share",
                    ) {
                        val text = "TVBox 配置「${snap.configName ?: "点播配置"}」\n$shareUrl"
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                            .putExtra(Intent.EXTRA_SUBJECT, snap.configName ?: "TVBox 配置")
                        runCatching { env.context.startActivity(Intent.createChooser(send, "分享配置地址").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    },
                )
            }
            if (lines.size > 1 && sub != null) {
                add(
                    ChoiceItem(
                        "sources.line", "线路", "多仓订阅里正在用的线路",
                        options = lines.map { ChoiceOption(it.name.ifBlank { it.url }) },
                        selected = lines.indexOfFirst { it.url == ready?.url }.coerceAtLeast(0),
                        style = ChoiceStyle.Dialog, keywords = "多仓 线路 仓库",
                    ) { i -> lines.getOrNull(i)?.let { vm.container.sources.selectLine(sub, it) } },
                )
            }
            add(
                ChoiceItem(
                    "sources.homeRec", "首页推荐", "首页顶部大图和推荐行的来源",
                    options = HomeRec.entries.map { ChoiceOption(it.label) },
                    selected = HomeRec.entries.indexOf(app.homeRec),
                    keywords = "home_rec 豆瓣 热播 推荐",
                ) { i -> vm.launch { settings.setHomeRec(HomeRec.entries[i]) } },
            )
            add(SettingSection("sources.discover", "发现"))
            add(
                ToggleItem(
                    "sources.discoverEnabled", "发现页",
                    "首页顶栏与电视侧栏的发现入口；关闭后不再请求目录，已缓存的榜单保留",
                    app.discover.enabled, keywords = "S24 发现 discover 目录",
                ) { v -> vm.launch { settings.setDiscoverEnabled(v) } },
            )
            DiscoverProvider.entries.forEach { provider ->
                add(
                    ToggleItem(
                        "sources.discover.${provider.id}", "${provider.label} 目录", provider.description,
                        app.discover.providerEnabled(provider), enabled = app.discover.enabled,
                        keywords = "发现 目录 TMDB 豆瓣 数据源 ${provider.id}",
                    ) { v -> vm.launch { settings.setDiscoverProvider(provider, v) } },
                )
            }
            add(SettingSection("sources.live", "直播"))
            add(
                CustomItem(
                    "sources.lives", "直播地址",
                    "配置里的直播源加上自己添加的；推送来的直播地址会替换配置里的；自己加的在没有点播配置时也能看",
                    value = if (ui.liveApiUrl != null) "用推送的地址" else "${snap.liveNames.size} 个", keywords = "live_api_url 直播源 m3u txt 频道列表",
                ) { LiveSourcesCard(ui, env) },
            )
            add(SettingSection("sources.devices", "其他设备"))
            val remote = ui.remote
            add(
                ActionItem(
                    "sources.remote", "远程管理", "手机或电脑扫码后推送配置、直播源、弹幕源和链接",
                    value = if (!remote.loaded) null else if (remote.lanAccess) "局域网可访问" else "已关闭局域网访问",
                    icon = Icons.Rounded.SettingsRemote, keywords = "推送 扫码 端口 局域网 本机名称",
                ) { env.open(RemoteManageRoute) },
            )
            add(
                ActionItem(
                    "sources.cast", "投屏接收",
                    if (remote.loaded && remote.dlnaRenderer) "别的设备能把视频投到「${remote.deviceName}」；开关和本机名称在远程管理里"
                    else "让别的设备用 DLNA 把视频投到这台设备上；开关和本机名称在远程管理里",
                    value = if (!remote.loaded) null else if (remote.dlnaRenderer) "已开启" else "已关闭",
                    icon = Icons.Rounded.Cast, keywords = "DLNA 投屏 接收 渲染器",
                ) { env.open(RemoteManageRoute) },
            )
            if (!env.tv) {
                add(
                    ActionItem(
                        "sources.nearby", "附近的电视", "遥控电视，推送片子、配置和搜索词",
                        icon = Icons.Rounded.Devices, keywords = "遥控 推送 电视 局域网",
                    ) { env.open(NearbyTvsRoute()) },
                )
            }
            add(
                ActionItem(
                    "sources.received", "最近收到", "别的设备推送过来的配置、直播源和链接",
                    icon = Icons.Rounded.Inbox, keywords = "推送 记录 收到",
                ) { env.open(ReceivedLogRoute) },
            )
        }
    }

    // ---------------------------------------------------------------- 播放

    private fun playback(): List<SettingNode> = buildList {
        add(SettingSection("playback.player", "播放器"))
        val liveKernels = LiveKernel.entries
        add(
            ChoiceItem(
                "playback.liveKernel", "直播播放器", "直播内核单独设置，不跟随点播；「系统」是 Media3 的平台解码",
                options = liveKernels.map { ChoiceOption(it.label) },
                selected = liveKernels.indexOf(player.live.kernel),
                keywords = "live_play_type 直播 内核 FSPlayer Media3",
            ) { i -> vm.launch { playerSettings.setLive { it.copy(kernel = liveKernels[i]) } } },
        )
        // 设计稿 S18：点播播放器三选一（系统 / Media3 / FSPlayer），IJK 没有依赖，单独标为不可用
        val kernels = listOf(PlaybackKernel.System, PlaybackKernel.Exo, PlaybackKernel.FsPlayer)
        add(
            ChoiceItem(
                "playback.kernel", "点播内核", "播放中也能在「更多」里临时切换；「系统」用 Media3 的平台解码",
                options = kernels.map { ChoiceOption(it.label) },
                selected = kernels.indexOf(player.kernel).coerceAtLeast(0),
                keywords = "内核 FSPlayer ijkplayer ExoPlayer Media3 系统 软硬解",
            ) { i -> vm.launch { playerSettings.setKernel(kernels[i]) } },
        )
        add(
            InfoItem(
                "playback.ijk", "IJK", "这个版本没有 ijkplayer 依赖，不能选；配置里的 ijk 解码选项组仍会读出来并按软/硬映射",
                value = "不可用", keywords = "ijkplayer IJK 内核",
            ),
        )
        // 设计稿 S18：解码读配置的 ijk 选项组（两组之间选择）；配置没有提供时退回本机的软/硬解开关
        val ijkGroups = ui.readyConfig?.ijk.orEmpty().filter { it.group.isNotBlank() }
        if (ijkGroups.isNotEmpty()) {
            val selected = ijkGroups.indexOfFirst { it.group == ui.ijkGroup }
                .takeIf { it >= 0 }
                ?: ijkGroups.indexOfFirst { decoderForIjkGroup(it.group) == player.decoder }.coerceAtLeast(0)
            add(
                ChoiceItem(
                    "playback.decoder", "解码", "来自配置的 ijk 选项组；Media3 / FSPlayer 按组名里的「软」「硬」映射到解码偏好，下一次起播时生效",
                    options = ijkGroups.map { g ->
                        ChoiceOption(g.group, g.options.take(4).joinToString("、") { "${it.name}=${it.value}" }.takeIf { it.isNotBlank() })
                    },
                    selected = selected,
                    keywords = "play_decode ijk 硬解 软解 MediaCodec 选项组",
                ) { i ->
                    val g = ijkGroups[i]
                    vm.setIjkGroup(g.group)
                    vm.launch { playerSettings.setDecoder(decoderForIjkGroup(g.group)) }
                },
            )
        } else {
            add(
                ChoiceItem(
                    "playback.decoder", "解码", "配置没有提供 ijk 选项组，这里用本机的软/硬解；下一次起播时生效",
                    options = listOf(ChoiceOption("硬解码"), ChoiceOption("软解码")),
                    selected = if (player.decoder == DecoderMode.Hardware) 0 else 1,
                    keywords = "play_decode 硬解 软解 MediaCodec",
                ) { i -> vm.launch { playerSettings.setDecoder(if (i == 0) DecoderMode.Hardware else DecoderMode.Software) } },
            )
        }
        add(
            ChoiceItem(
                "playback.render", "渲染方式", "黑屏或画面闪烁时换一种试试；下一次起播时生效",
                options = listOf(ChoiceOption("Texture"), ChoiceOption("Surface")),
                selected = if (player.render == RenderMode.Texture) 0 else 1,
                keywords = "play_render TextureView SurfaceView",
            ) { i -> vm.launch { playerSettings.setRender(if (i == 0) RenderMode.Texture else RenderMode.Surface) } },
        )
        add(SettingSection("playback.picture", "画面与操作"))
        add(
            ChoiceItem(
                "playback.aspect", "画面比例", "这里是默认值；播放中改的比例只对当前影片生效",
                options = AspectMode.entries.map { ChoiceOption(it.label) },
                selected = AspectMode.entries.indexOf(player.aspect),
                keywords = "play_scale 16:9 4:3 铺满 裁剪",
            ) { i -> vm.launch { playerSettings.setAspect(AspectMode.entries[i]) } },
        )
        val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)
        add(
            ChoiceItem(
                "playback.speed", "默认倍速", null,
                options = speeds.map { ChoiceOption(speedLabel(it)) },
                selected = speeds.indexOfFirst { abs(it - player.speed) < 0.01f }.coerceAtLeast(2),
                keywords = "play_speed 倍速",
            ) { i -> vm.launch { playerSettings.setSpeed(speeds[i]) } },
        )
        val longSpeeds = listOf(1.5f, 2f, 3f)
        add(
            ChoiceItem(
                "playback.longPress", "长按倍速", "按住屏幕或遥控器确认键时的倍速",
                options = longSpeeds.map { ChoiceOption(speedLabel(it)) },
                selected = longSpeeds.indexOfFirst { abs(it - player.longPressSpeed) < 0.01f }.coerceAtLeast(1),
                keywords = "play_long_press_speed",
            ) { i -> vm.launch { playerSettings.setLongPressSpeed(longSpeeds[i]) } },
        )
        val steps = listOf(5, 10, 15, 30, 60)
        add(
            ChoiceItem(
                "playback.step", "快进步长", "遥控器左右键、双击屏幕一次跳过的时长",
                options = steps.map { ChoiceOption("$it 秒") },
                selected = steps.indexOf(player.timeStepSec).takeIf { it >= 0 } ?: 1,
                keywords = "play_time_step 快退",
            ) { i -> vm.launch { playerSettings.setTimeStep(steps[i]) } },
        )
        add(
            ToggleItem("playback.passthrough", "音频直通", "杜比、DTS 原样交给功放解码", player.audioPassthrough, keywords = "player_audio_passthrough 杜比 DTS 功放") { v ->
                vm.launch { playerSettings.setAudioPassthrough(v) }
            },
        )
        add(ToggleItem("playback.autoNext", "自动连播", "一集播完接着播下一集", player.autoNext, keywords = "play_auto_next 下一集") { v -> vm.launch { playerSettings.setAutoNext(v) } })
        add(ToggleItem("playback.autoSkip", "跳过片头片尾", "按为这部剧设的片头片尾时间自动跳过", player.autoSkip, keywords = "play_auto_skip") { v -> vm.launch { playerSettings.setAutoSkip(v) } })
        add(
            ToggleItem(
                "playback.bottomProgress", "播放时显示进度条", "控制条隐藏时，在视频底部显示白色细进度条",
                player.showBottomProgress, keywords = "player_progress_bar 底部 进度条 常显",
            ) { v -> vm.launch { playerSettings.setShowBottomProgress(v) } },
        )
        add(
            ToggleItem(
                "playback.backgroundListen", "后台听",
                "开启后离开应用或熄屏时只播放声音，可通过通知栏 / 锁屏的媒体控制播放和暂停；与画中画二选一",
                player.backgroundListen, keywords = "player_background_listen 后台播放 后台听 熄屏 锁屏 音频 mediaControl MediaSession 画中画",
            ) { v ->
                vm.launch {
                    playerSettings.edit { it.copy(backgroundListen = v, pip = if (v) false else it.pip) }
                }
            },
        )
        if (!env.tv) {
            add(ToggleItem("playback.rotate", "自动横屏", "横向视频全屏时自动转成横屏", player.autoRotate, keywords = "play_auto_rotate 旋转") { v -> vm.launch { playerSettings.setAutoRotate(v) } })
            add(
                ToggleItem("playback.pip", "画中画", "播放时回到桌面，视频缩成小窗继续播；与后台听二选一", player.pip, keywords = "play_pip 小窗 后台听") { v ->
                    vm.launch {
                        playerSettings.edit { it.copy(pip = v, backgroundListen = if (v) false else it.backgroundListen) }
                    }
                },
            )
        }
        add(SettingSection("playback.error", "出错时"))
        add(
            ChoiceItem(
                "playback.autoChange", "自动换源",
                "起播失败、解析超时或连续卡顿 15 秒时：先换本站下一条线路，再换同名片源；「只提示」不自动执行",
                options = AutoChangeMode.entries.map { ChoiceOption(it.label) },
                selected = AutoChangeMode.entries.indexOf(player.autoChangeMode),
                keywords = "换源 失败 同名 自动 提示 倒计时",
            ) { i -> vm.launch { playerSettings.setAutoChangeMode(AutoChangeMode.entries[i]) } },
        )
        val externals = listOf<ExternalPlayer?>(null) + ExternalPlayer.entries
        add(
            ChoiceItem(
                "playback.external", "外部播放器", "长按播放按钮、或在播放页「用其它播放器打开」时使用",
                options = externals.map { ChoiceOption(it?.label ?: "每次询问") },
                selected = externals.indexOfFirst { (it?.code ?: 0) == player.externalPlayer }.coerceAtLeast(0),
                keywords = "pl MX Reex Kodi VLC",
            ) { i -> vm.launch { playerSettings.setExternalPlayer(externals[i]?.code ?: 0) } },
        )
        val snap = ui.snapshot
        if (snap.sitesWithPlayer > 0) {
            add(SettingSection("playback.sites", "站点单独指定"))
            add(
                ActionItem(
                    "playback.sitePlayers", "${snap.sitesWithPlayer} 个站点指定了播放器", sitePlayersSummary(),
                    value = "查看", keywords = "playerType 站点 播放器",
                ) { env.showDialog(SettingsDialog.SitePlayers) },
            )
        }
    }

    // ---------------------------------------------------------------- 视频标签

    private fun videoTags(): List<SettingNode> {
        val t = player.videoTags
        val url = t.configUrl.ifBlank { DEFAULT_VIDEO_TAG_URL }
        val state = ui.videoTags
        val status = when {
            state.loading -> if (state.filterCount > 0) "已加载 ${state.filterCount} 个标签，正在更新…" else "正在获取标签配置…"
            state.error != null -> state.error
            state.filterCount > 0 -> "已加载 ${state.filterCount} 个标签（${state.source}）"
            else -> "还没获取标签配置"
        }
        return buildList {
            add(
                CustomItem(
                    "videoTags.preview", "预览", "播放时点出控制层，标签显示在画面左上角",
                    value = if (t.enabled) null else "已关闭", keywords = "预览 标签 徽章 样式",
                ) { VideoTagPreview(ui, player) },
            )
            add(
                ToggleItem(
                    "videoTags.open", "显示视频标签", "点出播放控制层时，显示当前画面的分辨率、编码、HDR 和声道",
                    t.enabled, keywords = "显示 标签 徽章",
                ) { v -> vm.launch { playerSettings.setVideoTags { it.copy(enabled = v) } } },
            )
            add(SettingSection("videoTags.style", "样式"))
            add(
                ChoiceItem(
                    "videoTags.styleMode", "样式", "徽章用配置里的图片，文字是彩色小标签",
                    options = VideoTagStyle.entries.map { ChoiceOption(it.label) },
                    selected = VideoTagStyle.entries.indexOf(t.style), enabled = t.enabled,
                    keywords = "样式 徽章 文字 badge",
                ) { i -> vm.launch { playerSettings.setVideoTags { it.copy(style = VideoTagStyle.entries[i]) } } },
            )
            add(
                ChoiceItem(
                    "videoTags.sizeMode", "大小", null,
                    options = VideoTagSize.entries.map { ChoiceOption(it.label) },
                    selected = VideoTagSize.entries.indexOf(t.size), enabled = t.enabled,
                    keywords = "大小 徽章 字号",
                ) { i -> vm.launch { playerSettings.setVideoTags { it.copy(size = VideoTagSize.entries[i]) } } },
            )
            add(SettingSection("videoTags.groups", "标签"))
            // 硬件解码不是配置里的分组，由播放器当前解码方式直接得出
            add(
                ToggleItem(
                    "videoTags.group.hw", "硬件解码", "当前用硬解时显示 HW",
                    t.enabled && t.isGroupEnabled("hw"), enabled = t.enabled, keywords = "硬件解码 HW 硬解",
                ) { v -> vm.launch { playerSettings.setVideoTags { s -> s.copy(disabledGroups = s.disabledGroups.withGroup("hw", v)) } } },
            )
            ui.tagGroups.filter { it.id != "hw" }.forEach { g ->
                add(
                    ToggleItem(
                        "videoTags.group.${g.id}", g.name, null,
                        t.enabled && t.isGroupEnabled(g.id), enabled = t.enabled,
                        keywords = "标签 ${g.name} ${g.id}",
                    ) { v -> vm.launch { playerSettings.setVideoTags { s -> s.copy(disabledGroups = s.disabledGroups.withGroup(g.id, v)) } } },
                )
            }
            add(SettingSection("videoTags.config", "配置"))
            add(
                TextItem(
                    "videoTags.url", "标签配置", "决定可用标签、颜色和图片；清空恢复内置地址",
                    text = url, placeholder = DEFAULT_VIDEO_TAG_URL, emptyLabel = DEFAULT_VIDEO_TAG_URL,
                    keywords = "JSON 地址 badges-noframe 标签配置",
                    onSubmit = { value ->
                        val next = value.trim()
                        vm.launch {
                            playerSettings.setVideoTags { it.copy(configUrl = if (next == DEFAULT_VIDEO_TAG_URL) "" else next) }
                            videoTags.refresh(next, force = true)
                        }
                    },
                ),
            )
            add(
                ActionItem(
                    "videoTags.refresh", "重新获取", status, value = if (state.loading) "更新中" else null,
                    icon = Icons.Rounded.Refresh, navigates = false, enabled = !state.loading,
                    keywords = "刷新 重新获取 标签配置",
                ) { vm.container.videoTags.refresh(url, force = true) },
            )
        }
    }

    private fun Set<String>.withGroup(id: String, enabled: Boolean): Set<String> =
        if (enabled) this - id else this + id

    private fun sitePlayersSummary(): String {
        val sites = ui.readyConfig?.sites.orEmpty().filter { it.playerType >= 0 }
        val byType = sites.groupBy { it.playerType }.entries.joinToString("，") { (t, list) ->
            list.take(2).joinToString("") { "「${it.name}」" } + (if (list.size > 2) "等" else "") + "用" + playerTypeLabel(t)
        }
        return "$byType；播放时优先用站点指定的内核，没有对应实现时跟随全局设置"
    }

    // ---------------------------------------------------------------- 解析

    private fun parse(): List<SettingNode> = buildList {
        val parses = ui.readyConfig?.parses.orEmpty()
        val names = parses.map { it.name }
        add(
            ChoiceItem(
                "parse.default", "默认解析", if (parses.isEmpty()) "当前配置没有提供解析" else "需要解析的线路先用哪个；失败时按成功率换下一个",
                options = listOf(ChoiceOption("自动选择", "按最近的成功率排序")) + parses.map { ChoiceOption(it.name, parseTypeLabel(it.type)) },
                selected = (names.indexOf(player.parseDefault) + 1).coerceAtLeast(0),
                enabled = parses.isNotEmpty(), style = ChoiceStyle.Dialog,
                keywords = "parse_default 解析 vip 接口",
            ) { i -> vm.launch { playerSettings.setParseDefault(if (i == 0) "" else names[i - 1]) } },
        )
        add(
            InfoItem(
                "parse.webview", "网页解析内核", "网页解析和嗅探用系统 WebView；这个版本不带 XWalk",
                value = "系统 WebView", keywords = "parse_webview XWalk 嗅探",
            ),
        )
        add(SettingSection("parse.report", "解析报告"))
        add(
            CustomItem(
                "parse.stats", "各解析的成功率和平均耗时", "最近 20 次的结果；连续失败 3 次的会排到后面",
                value = "${ui.parseStats.size} 个", keywords = "统计 成功率 耗时 报告",
            ) { ParseReportCard(ui, env) },
        )
        add(
            ActionItem(
                "parse.clear", "清空解析统计", "清空后重新按配置顺序尝试", navigates = false,
                enabled = ui.parseStats.isNotEmpty(), keywords = "重置 统计",
            ) { vm.launch { parseStats.clear() } },
        )
    }

    // ---------------------------------------------------------------- 直播

    private fun live(): List<SettingNode> = buildList {
        val l = player.live
        add(ToggleItem("live.boot", "开机直接进入直播", "打开 myBox 时直接进直播页", app.startInLive, keywords = "DEFAULT_LOAD_LIVE 启动") { v -> vm.launch { settings.setStartInLive(v) } })
        add(
            ChoiceItem(
                "live.player", "直播播放器", "直播内核单独由 live_play_type 决定，不跟随点播",
                options = LiveKernel.entries.map { ChoiceOption(it.label) },
                selected = LiveKernel.entries.indexOf(l.kernel),
                keywords = "live_play_type 内核 Media3 FSPlayer",
            ) { i -> vm.launch { playerSettings.setLive { it.copy(kernel = LiveKernel.entries[i]) } } },
        )
        val timeouts = listOf(5, 10, 15, 20, 30)
        add(
            ChoiceItem(
                "live.timeout", "连接超时", "超过这个时间还没出画面，就换下一条线路",
                options = timeouts.map { ChoiceOption("$it 秒") },
                selected = timeouts.indexOf(l.connectTimeoutSec).takeIf { it >= 0 } ?: 1,
                keywords = "live_connect_timeout 换线",
            ) { i -> vm.launch { playerSettings.setLive { it.copy(connectTimeoutSec = timeouts[i]) } } },
        )
        add(ToggleItem("live.speed", "显示网速", null, l.showNetSpeed, keywords = "live_show_net_speed") { v -> vm.launch { playerSettings.setLive { it.copy(showNetSpeed = v) } } })
        add(ToggleItem("live.time", "显示时间", null, l.showTime, keywords = "live_show_time 时钟") { v -> vm.launch { playerSettings.setLive { it.copy(showTime = v) } } })
        add(ToggleItem("live.reverse", "换台方向反转", "上键变成下一个频道", l.reverse, keywords = "live_channel_reverse 上下键") { v -> vm.launch { playerSettings.setLive { it.copy(reverse = v) } } })
        add(ToggleItem("live.cross", "跨分组换台", "到组尾继续进入下一组", l.crossGroup, keywords = "live_cross_group") { v -> vm.launch { playerSettings.setLive { it.copy(crossGroup = v) } } })
        add(
            ChoiceItem(
                "live.aspect", "直播画面比例", null,
                options = AspectMode.entries.map { ChoiceOption(it.label) },
                selected = AspectMode.entries.indexOf(l.aspect), keywords = "live_scale",
            ) { i -> vm.launch { playerSettings.setLive { it.copy(aspect = AspectMode.entries[i]) } } },
        )
        add(
            TextItem(
                "live.epg", "节目单地址", "留空时跟随直播源；填了就所有直播源都用这个",
                text = l.epgUrl, placeholder = "https://…/e.xml 或 …/epg?ch={name}", emptyLabel = "跟随直播源",
                keywords = "epg_url EPG 节目单 xmltv",
                validate = { t -> if (t.isBlank() || t.trim().startsWith("http://") || t.trim().startsWith("https://")) null else "要以 http:// 或 https:// 开头" },
            ) { t -> vm.launch { playerSettings.setLive { it.copy(epgUrl = t.trim()) } } },
        )
    }

    // ---------------------------------------------------------------- 字幕与弹幕

    private fun subtitle(): List<SettingNode> = buildList {
        val d = player.danmaku
        add(CustomItem("subtitle.preview", "预览", "字号、偏移和弹幕设置实时反映在这里") { SubtitleDanmakuPreview(player) })
        add(SettingSection("subtitle.sub", "字幕"))
        add(
            StepperItem(
                "subtitle.size", "字号", "相对默认字号缩放",
                value = "${SettingsSummary.subtitleSp(player.subtitleSize)}",
                canDecrease = player.subtitleSize > 50, canIncrease = player.subtitleSize < 200,
                keywords = "subtitle_text_size 字幕大小",
                onDecrease = { vm.launch { playerSettings.edit { it.copy(subtitleSize = (it.subtitleSize - 5).coerceIn(50, 200)) } } },
                onIncrease = { vm.launch { playerSettings.edit { it.copy(subtitleSize = (it.subtitleSize + 5).coerceIn(50, 200)) } } },
            ),
        )
        add(
            StepperItem(
                "subtitle.delay", "时间偏移", "字幕早了往正调；长按连续调整，播放中也能改",
                value = SettingsSummary.delayLabel(player.subtitleDelayMs),
                canDecrease = player.subtitleDelayMs > -30_000, canIncrease = player.subtitleDelayMs < 30_000,
                keywords = "subtitle_time_delay 同步 提前 推后",
                onDecrease = { vm.launch { playerSettings.edit { it.copy(subtitleDelayMs = (it.subtitleDelayMs - 100).coerceIn(-30_000, 30_000)) } } },
                onIncrease = { vm.launch { playerSettings.edit { it.copy(subtitleDelayMs = (it.subtitleDelayMs + 100).coerceIn(-30_000, 30_000)) } } },
            ),
        )
        add(SettingSection("subtitle.danmaku", "弹幕"))
        add(ToggleItem("danmaku.open", "显示弹幕", null, d.open, keywords = "danmu_open") { v -> vm.launch { playerSettings.setDanmaku { it.copy(open = v) } } })
        add(
            StepperItem(
                "danmaku.lines", "最多行数", null, value = "${d.maxLine} 行",
                canDecrease = d.maxLine > 1, canIncrease = d.maxLine < 15, enabled = d.open,
                keywords = "danmu_max_line",
                onDecrease = { vm.launch { playerSettings.setDanmaku { it.copy(maxLine = (it.maxLine - 1).coerceIn(1, 15)) } } },
                onIncrease = { vm.launch { playerSettings.setDanmaku { it.copy(maxLine = (it.maxLine + 1).coerceIn(1, 15)) } } },
            ),
        )
        add(
            ChoiceItem(
                "danmaku.area", "显示区域", null,
                options = DanmakuArea.entries.map { ChoiceOption(if (it == DanmakuArea.Lines) "按行数" else it.label) },
                selected = DanmakuArea.entries.indexOf(d.area), enabled = d.open, keywords = "danmu_area 半屏 满屏",
            ) { i -> vm.launch { playerSettings.setDanmaku { it.copy(area = DanmakuArea.entries[i]) } } },
        )
        val alphas = listOf(0.4f, 0.6f, 0.8f, 0.9f, 1f)
        add(
            ChoiceItem(
                "danmaku.alpha", "不透明度", null,
                options = alphas.map { ChoiceOption("${(it * 100).roundToInt()}%") },
                selected = nearest(alphas, d.alpha), enabled = d.open, keywords = "danmu_alpha 透明",
            ) { i -> vm.launch { playerSettings.setDanmaku { it.copy(alpha = alphas[i]) } } },
        )
        val speeds = listOf(2.0f to "慢", 1.5f to "中等", 1.0f to "快", 0.7f to "很快")
        add(
            ChoiceItem(
                "danmaku.speed", "滚动速度", null,
                options = speeds.map { ChoiceOption(it.second) },
                selected = nearest(speeds.map { it.first }, d.speed), enabled = d.open, keywords = "danmu_speed",
            ) { i -> vm.launch { playerSettings.setDanmaku { it.copy(speed = speeds[i].first) } } },
        )
        val sizes = listOf(0.6f, 0.8f, 1.0f, 1.2f, 1.5f)
        add(
            ChoiceItem(
                "danmaku.size", "弹幕字号", null,
                options = sizes.map { ChoiceOption("%.1f 倍".format(it)) },
                selected = nearest(sizes, d.sizeScale), enabled = d.open, keywords = "danmu_size_scale",
            ) { i -> vm.launch { playerSettings.setDanmaku { it.copy(sizeScale = sizes[i]) } } },
        )
        add(ToggleItem("danmaku.random", "随机颜色", "忽略弹幕自带的颜色", d.randomColor, enabled = d.open, keywords = "danmu_random_color") { v -> vm.launch { playerSettings.setDanmaku { it.copy(randomColor = v) } } })
        add(
            TextItem(
                "danmaku.api", "弹幕源", "可以手动填写，也可以用远程管理从手机推送",
                text = d.api, placeholder = "https://…", emptyLabel = "未设置", keywords = "danmu_api 弹幕接口",
                validate = { t -> if (t.isBlank() || t.trim().startsWith("http")) null else "要以 http:// 或 https:// 开头" },
            ) { t -> vm.launch { playerSettings.setDanmaku { it.copy(api = t.trim()) } } },
        )
    }

    // ---------------------------------------------------------------- 网络

    private fun network(): List<SettingNode> = buildList {
        val n = app.network
        val cfg = ui.readyConfig
        val dohs = TvBoxNetwork.dohCandidates(cfg)
        add(
            ChoiceItem(
                "network.doh", "DNS", "用 DoH 绕开运营商 DNS 污染；配置里带的 DoH 也会列出来",
                options = dohs.map { ChoiceOption(dohLabel(it), it.url.takeIf { u -> u.isNotBlank() }) },
                selected = dohs.indexOfFirst { !it.isSystem && it.url.trim() == n.dohUrl.trim() }.takeIf { it >= 0 } ?: 0,
                style = ChoiceStyle.Dialog, keywords = "doh_url doh_json DoH 腾讯 阿里 360",
            ) { i ->
                val d = dohs[i]
                vm.launch { settings.setNetwork { it.copy(dohName = dohLabel(d), dohUrl = if (d.isSystem) "" else d.url) } }
            },
        )
        val hosts = cfg?.hosts?.size ?: 0
        add(
            ToggleItem(
                "network.hosts", "使用配置的 hosts", if (hosts > 0) "配置里有 $hosts 条「域名=IP」覆盖" else "当前配置没有 hosts",
                n.useHosts, keywords = "hosts 域名 IP",
            ) { v -> vm.launch { settings.setNetwork { it.copy(useHosts = v) } } },
        )
        add(
            ChoiceItem(
                "network.proxy", "代理",
                when (n.proxyMode) {
                    ProxyMode.Off -> "所有请求直连（系统代理仍然生效）"
                    ProxyMode.Config -> if ((cfg?.proxy?.size ?: 0) > 0) "按配置的 ${cfg?.proxy?.size} 条规则，命中的域名走代理" else "当前配置没有代理规则"
                    ProxyMode.Custom -> "所有请求都走下面填的代理"
                },
                options = ProxyMode.entries.map { ChoiceOption(it.label) },
                selected = ProxyMode.entries.indexOf(n.proxyMode), style = ChoiceStyle.Dialog,
                keywords = "proxy 代理 socks http",
            ) { i -> vm.launch { settings.setNetwork { it.copy(proxyMode = ProxyMode.entries[i]) } } },
        )
        add(
            TextItem(
                "network.customProxy", "自定义代理", "http://用户:密码@主机:端口 或 socks5://主机:端口",
                text = n.customProxy, placeholder = "socks5://192.168.1.2:1080", emptyLabel = "未设置",
                enabled = n.proxyMode == ProxyMode.Custom, keywords = "socks5 http 代理地址",
                validate = { t -> if (t.isBlank() || AppNetwork.isValidProxy(t)) null else "格式不对：要写成 socks5://主机:端口 或 http://主机:端口" },
            ) { t -> vm.launch { settings.setNetwork { it.copy(customProxy = t.trim()) } } },
        )
        add(
            TextItem(
                "network.ua", "User-Agent", "请求没有自带 UA 时用这个；站点和直播源自己的 UA 优先",
                text = n.userAgent, placeholder = "okhttp/5.0", emptyLabel = "默认", keywords = "UA 请求头 浏览器标识",
            ) { t -> vm.launch { settings.setNetwork { it.copy(userAgent = t.trim()) } } },
        )
    }

    // ---------------------------------------------------------------- 外观

    private fun appearance(): List<SettingNode> = buildList {
        val sources = ColorSource.entries.filter { it != ColorSource.System || systemColorAvailable }
        add(
            ChoiceItem(
                "appearance.source", "主题色从哪里来", null,
                options = sources.map { s -> ChoiceOption(s.label, s.description) { ColorSourceSwatch(s, app) } },
                selected = sources.indexOf(app.colorSource).coerceAtLeast(0), style = ChoiceStyle.Cards,
                keywords = "取色 封面 品牌色 系统取色 壁纸 动态色",
            ) { i -> vm.launch { settings.setColorSource(sources[i]) } },
        )
        add(
            ChoiceItem(
                "appearance.mode", "深浅色", if (env.tv) "电视上始终使用深色" else null,
                options = ThemeMode.entries.map { ChoiceOption(it.label) },
                selected = ThemeMode.entries.indexOf(app.themeMode), enabled = !env.tv,
                keywords = "深色 浅色 夜间 暗色",
            ) { i -> vm.launch { settings.setThemeMode(ThemeMode.entries[i]) } },
        )
        add(ToggleItem("appearance.black", "纯黑背景", "深色时用纯黑，OLED 屏更省电", app.pureBlack, keywords = "OLED 黑色 AMOLED") { v -> vm.launch { settings.setPureBlack(v) } })
        add(
            ToggleItem(
                "appearance.blur", "模糊材质", "关闭后改用不透明底色" + if (env.tv) "；电视默认关闭" else "；电视默认关闭",
                app.blurEnabled(env.tv), keywords = "毛玻璃 模糊 Haze 性能",
            ) { v -> vm.launch { settings.setBlur(v) } },
        )
        add(
            ChoiceItem(
                "appearance.palette", "取色风格",
                if (app.colorSource == ColorSource.System) "系统取色时由系统决定" else "封面颜色在界面里占多大比重",
                options = PaletteChoice.entries.map { p -> ChoiceOption(p.label, p.description) { PaletteSwatch(p, app) } },
                selected = PaletteChoice.entries.indexOf(app.palette), enabled = app.colorSource != ColorSource.System,
                style = ChoiceStyle.Dialog, keywords = "PaletteStyle 忠于封面 柔和 鲜艳 表现力",
            ) { i -> vm.launch { settings.setPalette(PaletteChoice.entries[i]) } },
        )
        add(ToggleItem("appearance.wallpaper", "首页壁纸", "没有推荐海报时，用配置自带的壁纸", app.homeWallpaper, keywords = "wallpaper 背景") { v -> vm.launch { settings.setHomeWallpaper(v) } })
        add(
            ChoiceItem(
                "appearance.scale", "界面大小", "文字和卡片一起缩放",
                options = UiScale.entries.map { ChoiceOption(it.label) },
                selected = UiScale.entries.indexOf(app.uiScale), style = ChoiceStyle.Dialog, keywords = "字体 缩放 大字",
            ) { i -> vm.launch { settings.setUiScale(UiScale.entries[i]) } },
        )
        add(
            ChoiceItem(
                "appearance.layout", "布局模式", "盒子把自己报成手机时，在这里改成电视；手动选择时同时锁定屏幕方向",
                options = LayoutMode.entries.map { ChoiceOption(it.label) },
                selected = LayoutMode.entries.indexOf(app.layoutMode), style = ChoiceStyle.Dialog,
                keywords = "电视 平板 手机 横屏 竖屏 方向 投影仪",
            ) { i -> vm.launch { settings.setLayoutMode(LayoutMode.entries[i]) } },
        )
        if (env.tv) {
            add(
                ActionItem(
                    "appearance.tvNavigation", "电视侧边栏", "自定义入口顺序，隐藏不需要的直播、搜索或媒体库",
                    value = "${app.tvNavigation.count { !it.hidden }} 个显示",
                    keywords = "导航 侧栏 排序 隐藏 首页 直播 搜索 媒体库 我的",
                ) { env.open(TvNavigationRoute) },
            )
        }
        add(ToggleItem("appearance.motion", "减少动效", "关掉形变和弹性动画，只保留淡入淡出", app.reduceMotion, keywords = "动画 晕动") { v -> vm.launch { settings.setReduceMotion(v) } })
    }

    // ---------------------------------------------------------------- 搜索

    private fun search(): List<SettingNode> = buildList {
        add(
            ChoiceItem(
                "search.view", "搜索结果显示", null,
                options = listOf(ChoiceOption("列表"), ChoiceOption("缩略图")),
                selected = if (ui.searchGrid) 1 else 0, keywords = "search_view 海报 列表",
            ) { i -> vm.launch { vodPrefs.setSearchGrid(i == 1) } },
        )
        add(
            ToggleItem(
                "search.fast", "快速搜索", "只搜支持快速搜索的站点，结果来得更快",
                ui.fastSearch, keywords = "fast_search_mode quickSearch",
            ) { v -> vm.launch { vodPrefs.setFastSearch(v) } },
        )
        add(
            ActionItem(
                "search.sites", "参与搜索的站点", "在配置管理的站点列表里逐个开关",
                value = "${ui.searchSites} 个", keywords = "checked_sources_for_search 站点 搜索源",
            ) { env.open(SourcesRoute) },
        )
    }

    // ---------------------------------------------------------------- 数据

    private fun data(): List<SettingNode> = buildList {
        val limits = listOf(50, 100, 200, 500, 1000)
        add(
            ChoiceItem(
                "data.history", "观看历史保留", "超出后删掉最早的记录",
                options = limits.map { ChoiceOption("$it 条") },
                selected = limits.indexOf(app.historyLimit).takeIf { it >= 0 } ?: 1,
                keywords = "history_num 历史 条数",
            ) { i -> vm.launch { settings.setHistoryLimit(limits[i]) } },
        )
        add(
            ActionItem(
                "data.backup", "备份与恢复", "导出历史、收藏、进度和设置；也能导入旧版 TVBox 的数据库",
                icon = Icons.Rounded.Backup, keywords = "备份 恢复 导入 导出 tvbox.v3.db",
            ) { env.open(LocalDataRoute) },
        )
        add(
            ActionItem(
                "data.sync", "同步", "收藏、进度和配置在多台设备之间同步；数据放在你自己的网盘或代码片段里",
                value = ui.syncSummary ?: "未开启", icon = Icons.Rounded.CloudSync,
                keywords = "WebDAV Gist Gitee 坚果云 云同步",
            ) { env.open(SyncRoute) },
        )
        add(SettingSection("data.components", "运行组件"))
        ui.components.forEach { s ->
            add(
                ActionItem(
                    "data.component.${s.component.key}", s.component.title, componentDescription(s),
                    value = componentValue(s), icon = Icons.Rounded.Extension, navigates = false,
                    keywords = "运行组件 组件 插件 下载 ${s.component.key} Python BT 磁力 QuickJS JS 引擎 Node.js CatVodOpen",
                ) { env.showDialog(SettingsDialog.Component(s.component)) },
            )
        }
        add(SettingSection("data.storage", "缓存与存储"))
        add(
            CustomItem(
                "data.cache", "缓存占用", "网络、图片、BT、爬虫、字幕和安装包缓存，可以逐项清理",
                value = ui.storage.filter { it.clearable }.sumOf { it.size ?: 0 }.let { formatSize(it) },
                keywords = "缓存 清理 存储 空间",
            ) { StorageCard(ui, env) },
        )
        add(
            ActionItem(
                "data.downloads", "离线缓存的视频", "在「下载」里逐个管理",
                value = ui.storage.firstOrNull { it.id == "downloads" }?.size?.let { formatSize(it) },
                icon = Icons.Rounded.Download, keywords = "下载 离线",
            ) { env.open(DownloadsRoute) },
        )
    }

    // ---------------------------------------------------------------- 关于与更新

    private fun about(): List<SettingNode> = buildList {
        add(CustomItem("about.header", "版本", value = "${ui.snapshot.versionName}") { AboutHeader() })
        add(CustomItem("about.update", "应用内更新", "检查、下载并校验新版本", keywords = "升级 新版本 检查更新") { UpdateCard(ui, env) })
        add(
            ChoiceItem(
                "about.channel", "更新通道", "测试版每次提交都会构建，可能不稳定，随时可以切回正式版",
                options = UpdateChannel.entries.map { ChoiceOption(it.label) },
                selected = UpdateChannel.entries.indexOf(app.updateChannel), keywords = "稳定版 测试版 dev",
            ) { i ->
                val target = UpdateChannel.entries[i]
                // 设计稿 S22：切换前先说明风险；从测试版切回正式版不会装上构建号更低的旧版
                if (target == app.updateChannel) Unit else env.showDialog(SettingsDialog.ChannelSwitch(target))
            },
        )
        add(
            CustomItem(
                "about.mirrorTable", "镜像线路延迟", "逐线路测速；手动选的线路排第一，只加速下载的线路会标出来",
                value = if (app.githubMirror == GithubMirror.Auto) "自动测速" else app.githubMirror.label,
                keywords = "镜像 测速 延迟 线路 ghproxy",
            ) { MirrorLatencyCard(env) },
        )
        add(
            ChoiceItem(
                "about.mirror", "GitHub 镜像源", "直连超时时，检查更新与下载安装包改走镜像",
                options = GithubMirror.entries.map { mirror ->
                    ChoiceOption(
                        mirror.label,
                        when (mirror) {
                            GithubMirror.Auto -> "并发测速所有线路，选最快可达者"
                            GithubMirror.Direct -> "不走代理；api.github.com 被限流时检查更新会失败"
                            GithubMirror.ProxyOrg, GithubMirror.ProxyCom -> "更新检查与下载都可用"
                            else -> "只加速安装包下载，检查更新仍走其它线路"
                        },
                    )
                },
                selected = GithubMirror.entries.indexOf(app.githubMirror),
                keywords = "github 镜像 加速 代理 ghproxy 线路",
            ) { i -> vm.launch { settings.setGithubMirror(GithubMirror.entries[i]) } },
        )
        add(ToggleItem("about.autoCheck", "启动时自动检查", null, app.autoCheckUpdate, keywords = "自动更新") { v -> vm.launch { settings.setAutoCheckUpdate(v) } })
        add(SettingSection("about.feedback", "问题反馈"))
        add(
            ActionItem(
                "about.feedbackPage", "问题反馈", "崩溃报告、运行日志、诊断包，到 GitHub 提问",
                icon = Icons.Rounded.BugReport, keywords = "反馈 崩溃 日志 诊断 bug issue",
            ) { env.open(FeedbackRoute) },
        )
        add(ToggleItem("about.log", "运行日志", "只留最近 ${AppLog.MAX_ENTRIES} 条，不写网址参数和账号", app.internalLog, keywords = "internal_log_enabled 日志") { v -> vm.launch { settings.setInternalLog(v) } })
        add(
            ActionItem(
                "about.logView", "查看运行日志", if (app.internalLog) "复制或分享最近的日志" else "运行日志已关闭，打开后才会记录",
                icon = Icons.AutoMirrored.Rounded.Article, keywords = "日志 log 查看 复制",
            ) { env.open(AppLogRoute) },
        )
        add(ToggleItem("about.debug", "播放器调试信息", "在画面上显示内核、码率、丢帧和缓冲", app.debugOpen, keywords = "debug_open 调试 码率 丢帧") { v -> vm.launch { settings.setDebugOpen(v) } })
        add(SettingSection("about.open", "开源"))
        add(
            ActionItem("about.source", "源代码", "github.com/mytv-android/myBox", icon = Icons.Rounded.Code, keywords = "GitHub 开源") {
                runCatching { env.context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            },
        )
        add(ActionItem("about.licenses", "开源许可与第三方声明", "myBox 以 GNU AGPL-3.0 开源", icon = Icons.Rounded.Gavel, keywords = "许可证 license AGPL") { env.open(LicensesRoute) })
    }

    companion object {
        fun speedLabel(v: Float): String = (if (v == v.toInt().toFloat()) "${v.toInt()}" else "$v".trimEnd('0')) + "×"

        /** 配置里的 ijk 解码组名 → 本机的软/硬解码偏好（Media3 / FSPlayer 没有 IJK 的两组参数）。 */
        fun decoderForIjkGroup(group: String): DecoderMode {
            val g = group.lowercase()
            return when {
                g.contains("软") || g.contains("sw") || g.contains("software") -> DecoderMode.Software
                else -> DecoderMode.Hardware
            }
        }

        fun playerTypeLabel(type: Int): String = when (type) {
            0 -> "系统播放器"
            1 -> "IJK"
            2 -> "Exo"
            else -> "全局设置"
        }

        fun parseTypeLabel(type: Int): String = when (type) {
            0 -> "网页嗅探"
            1 -> "JSON"
            2 -> "JSON 扩展"
            3 -> "聚合"
            4 -> "超级解析"
            else -> "类型 $type"
        }

        fun dohLabel(d: Doh): String = when {
            d.isSystem -> "系统"
            d.name.equals("Tencent", true) -> "腾讯"
            d.name.equals("Alibaba", true) -> "阿里"
            else -> d.name.ifBlank { d.url.substringAfter("://").substringBefore('/') }
        }

        fun nearest(values: List<Float>, v: Float): Int = values.indices.minByOrNull { abs(values[it] - v) } ?: 0

        fun formatSize(bytes: Long): String = when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024L * 1024 -> "%.0f KB".format(bytes / 1024.0)
            bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
            else -> "%.2f GB".format(bytes / 1073741824.0)
        }
    }
}
