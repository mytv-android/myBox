plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.library")
}

// FFmpeg 音频解码扩展：官方 androidx/media 1.11.1 的 libraries/decoder_ffmpeg 原样引入（只保留音频解码器），
// libffmpegJNI.so 用官方 build_ffmpeg.sh + FFmpeg 6.0 按 4 个 ABI 预编译后放在 src/main/jniLibs。
// 来源与构建参数见 README.md。
android {
    namespace = "androidx.media3.decoder.ffmpeg"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        // native 方法名不能被混淆；growOutputBuffer 由 native 回调
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // 与宿主同一份官方 media3（Google Maven），扩展只编自己的类
    implementation(libs.androidx.media3.exoplayer)
    // 源码里的 @Nullable / @MonotonicNonNull 只是编译期注解，运行时不需要
    compileOnly(libs.androidx.annotation)
    compileOnly(libs.checkerframework.qual)
}
