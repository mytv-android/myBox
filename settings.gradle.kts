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
// 媒体库协议层：Emby / Jellyfin、WebDAV、AList、SMB 与刮削，纯 Kotlin/JVM
include(":media")
