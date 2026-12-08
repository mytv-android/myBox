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
