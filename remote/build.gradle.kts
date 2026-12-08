plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// 投屏与远程管理的协议层（设计稿 S17 / S19，规范 §5.13、§8.2、§8.8）：
// DLNA 控制端与渲染端、TVBox 的 /action 推送协议、文件管理路由、管理网页、附近设备扫描。纯 JVM，界面在 app 里。
dependencies {
    api(project(":tvbox"))
    implementation(project(":server"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
