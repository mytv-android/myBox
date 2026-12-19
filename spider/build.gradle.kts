plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.library")
}

android {
    namespace = "com.github.mytv.box.spider"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // 公开爬虫 jar 按类名/方法签名反射调用宿主（com.github.catvod.*、okhttp3、gson、jsoup …），必须保持不混淆
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    api(project(":tvbox"))
    // 爬虫 jar 在编译期只依赖这些库的 API（compileOnly），运行期由宿主提供
    api(libs.okhttp)
    api(libs.gson)
    api(libs.jsoup)
    // QuickJS 的 Java 绑定；原生库 libquickjs-android-wrapper.so 是运行组件（components/quickjs），按需下载，
    // QuickJSLoader 由本模块提供（src/main/java/com/whl/quickjs/android）
    implementation(libs.quickjs.java)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
