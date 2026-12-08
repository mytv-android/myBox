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
// Python 爬虫（Chaquopy）：单独成模块，app 按需引入（会显著增大 APK）
include(":spider-py")
// 媒体库协议层：Emby / Jellyfin、WebDAV、AList、SMB 与刮削，纯 Kotlin/JVM
include(":media")
// 投屏与远程管理协议层（DLNA、/action 推送、文件管理、管理网页）：纯 JVM
include(":remote")
// 磁力 / BT / 迅雷链接播放（libtorrent4j，按 ABI 带原生库）：Android 库
include(":torrent")
