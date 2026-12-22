pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "myBox"
include(":app")
// TVBox 协议层：纯 Kotlin/JVM，不依赖 Android，单元测试直接在 JVM 上跑
include(":tvbox")
// 本地 HTTP 服务（爬虫代理、远程管理、SMB 播放转发共用一个端口）：纯 JVM
include(":server")
// type 3 爬虫（jar / JS / drpy2）与 type 4 接口：Android 库，依赖 :tvbox
include(":spider")
// 媒体库协议层：Emby / Jellyfin、WebDAV、AList、SMB 与刮削，纯 Kotlin/JVM
include(":media")
// Conflux JS 扩展（https://docs.conflux.one/）：扩展包、订阅、QuickJS 运行时与 TVBox 源适配
include(":conflux")
// 投屏与远程管理协议层（DLNA、/action 推送、文件管理、管理网页）：纯 JVM
include(":remote")
// 应用内智能助手（myHarness）：模型协议、流式适配、Agent 循环与工具网关，纯 Kotlin/JVM
include(":harness")
// 磁力 / BT / 迅雷链接播放（libtorrent4j 的 Java 绑定）：Android 库
include(":torrent")
// 运行组件：Python 运行时、BT 引擎、JS 引擎各自按 ABI 打包成独立 APK，不随 app 安装，
// 发布在 GitHub Releases（components 标签），app 用到时下载
include(":components:python")
include(":components:torrent")
include(":components:quickjs")
include(":components:node")
// FSPlayer 播放内核的原生库（libfsplayer.so，按 ABI 打包；Java 绑定随 app）
include(":components:fsplayer")
// FFmpeg 音频解码扩展：官方 media3 的 decoder_ffmpeg 源码，原生库按 ABI 预编译随包打入
include(":player-ffmpeg")
