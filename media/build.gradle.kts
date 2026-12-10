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

dependencies {
    // OkHttp / kotlinx.serialization / 协程与本地服务契约（LocalRoute）都从 :tvbox 透传
    api(project(":tvbox"))
    implementation(libs.smbj)
    implementation(libs.jcifs.ng)
    implementation(libs.bouncycastle.bcprov)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // 线上冒烟测试（Jellyfin 公共演示服务器）默认跳过：./gradlew :media:test -Pmedia.liveSmoke=true
    systemProperty("media.liveSmoke", providers.gradleProperty("media.liveSmoke").getOrElse("false"))
    // 真 SMB 服务器联调（如 impacket smbserver）默认跳过：-Pmedia.smbUrl=smb://user:pass@127.0.0.1:4455/SHARE
    systemProperty("media.smbUrl", providers.gradleProperty("media.smbUrl").getOrElse(""))
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
