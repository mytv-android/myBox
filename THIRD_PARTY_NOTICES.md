# 第三方声明（Third-party notices）

myBox 本身以 **GNU Affero General Public License v3.0**（SPDX：`AGPL-3.0-only`）发布，全文见仓库根目录的 [`LICENSE`](LICENSE)。
Copyright (C) 2026 mytv-android contributors，源码：<https://github.com/mytv-android/myBox>。

本文件列出随 APK 与在线下发的运行组件（Python 运行时、BT 引擎、JS 引擎、Node.js 运行时、FSPlayer 播放内核，见下）分发的全部第三方组件，按许可证分组。每个许可证的完整文本都打包在应用里的
`app/src/main/assets/licenses/`，在 **我的 → 开源许可与第三方声明** 中可以逐项查看；
那一屏读取的 `app/src/main/assets/licenses/notices.json` 与本文件内容一一对应。

清单来源：`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`（2026-12-09）解析出的全部 `group:artifact`，
加上 `coreLibraryDesugaring` 引入的 `desugar_jdk_libs_nio`、运行组件（`components/*`）里的 Python 运行时、pip 包与原生库，以及原生库里静态链接的组件。版本号是**实际解析出的版本**，可能高于
`gradle/libs.versions.toml` 里声明的版本（例如 `androidx.core:core-ktx` 声明 1.19.1，被 Material 3 alpha 的约束提升到 1.20.0-alpha01）。
`androidx.compose:compose-bom`、`kotlinx-coroutines-bom`、`kotlinx-serialization-bom` 只是版本对齐用的 POM，不含代码，不列入。
Kotlin Multiplatform 库在 Android 上解析出的 `-android` / `-jvm` 平台构件与其主构件视为同一项。

## 移植的源代码（TVBox 系客户端）

myBox 依据公开资料与本仓库自己整理的规范 [`TVBox协议与实现规范.md`](TVBox协议与实现规范.md) 实现 TVBox 的配置协议与站点源协议。
为了让现成的 jar / JS / Python 爬虫不改一行就能加载，下面这些文件**移植或改写自** TVBox 系开源客户端，
每个文件的头注释都写明了对应的原文件。它们与 myBox 其余代码一起以 AGPL-3.0 发布；
FongMi/TV 的部分依 GPL-3.0 第 13 条与 AGPL-3.0 组合，这部分本身仍按 GPL-3.0 授权
（全文 [`GPL-3.0.txt`](app/src/main/assets/licenses/GPL-3.0.txt)，AGPL-3.0 全文 [`AGPL-3.0.txt`](app/src/main/assets/licenses/AGPL-3.0.txt)）。

| 来源 | 许可证 | myBox 里的文件 |
| --- | --- | --- |
| [TVBoxOS-M3](https://github.com/peter-wins/TVBoxOS-M3) | AGPL-3.0 | `spider`：`com/github/catvod/crawler/Spider.java`、`SpiderApi.java`；`com/mytv/box/spider/js/HtmlParser.java`、`DataUtils.java`、`RSAEncrypt.java`；`JsSpider.kt`、`JsHost.kt`、`jar/JarLoader.kt`（加载流程与函数集合）<br>`components/python`：`src/main/python/` 下的 `app.py`、`runner.py`、`trigger.py`、`crypto_protocol_dh.py`、`base/spider.py`、`base/htmlParser.py`、`base/localProxy.py`；`PythonComponent.java`、`PythonSpider.java`（加载流程）；`spider` 里的 `py/PyHost.kt`<br>`tvbox`：`danmaku/DanmakuApi.kt`、`danmaku/DanmakuParser.kt`、`live/ChannelNames.kt`、`live/XmlTvParser.kt` |
| [FongMi/TV](https://github.com/FongMi/TV) | GPL-3.0 | `spider`：`com/github/catvod/utils/` 下的 `Asset`、`Crypto`、`Dialog`、`Json`、`Path`、`Prefers`、`Shell`、`Trans`、`UriUtil`、`Util`；`net/NetOptions.java`；按 FongMi SDK 签名重写的 `net/Net`、`OkHttp`、`Download`、`NetSocket`、`OkDns` 与 `Init`、`Proxy`、`Runtime`、`utils/Js`、`utils/Local`、`utils/Task`、`crawler/SpiderDebug`<br>`tvbox`：`live/XmlTvParser.kt`（EPG 解析语义）、`danmaku/DanmakuApi.kt`（占位符编码） |
| [MarcoMovie](https://github.com/Pilipala9919/MarcoMovie) | GPL-3.0 | `app`：`netdisk/NetdiskAuth.kt`、`NetdiskCredentials.kt`、`NetdiskStore.kt`、`NetdiskMirror.kt`（夸克 / UC / 百度 / 阿里云盘 / 115 / 123 的扫码登录流程，以及网盘凭据校验与同步到爬虫目录的规则；对应原文件 `NetdiskAuthService.java`、`ExtendedQrLogin.java`、`NetdiskStore.java`、`NetdiskCookieSync.java`） |

只做了「格式兼容」、没有移植代码的：FongMi `tv.backup` 备份格式（`BackupCodec.kt` 按格式自行实现）、
Kodi `pvr.iptvsimple` 的回看占位符（`CatchupUrlBuilder.kt`）、Kodi NFO 文件格式（`media/scrape/Nfo.kt`）、
SMB 的 srvsvc 共享列举（`Srvsvc.kt` 按 MS-SRVS 规范实现）。

## 图标与品牌素材

- 启动图标（`res/mipmap-*`、`res/drawable/ic_launcher_*.xml`）、Android TV 横幅（`res/drawable/tv_banner*.xml`）
  和 TCL 桌面应用卡片（`assets/tcl_launcher_card.png`）是本项目自己的美术作品，属于 my 系列品牌，随本项目以 AGPL-3.0 发布。
- 横幅上的 “myBox” 字样是用 [Google Sans Flex](https://github.com/googlefonts/googlesans-flex)
  （Copyright 2025 The Google Sans Flex Project Authors，SIL Open Font License 1.1）排版后转成的矢量轮廓。
  **APK 里不包含任何字体文件**，只有转好的路径数据。
- 桌面小组件与长按图标快捷方式里的矢量图形（`res/drawable/ic_widget_*.xml`、`ic_shortcut_*.xml`、`widget_continue_preview_image.xml`
  里的 play_arrow、refresh、search、live_tv、qr_code_scanner、history）取自 [Material Icons](https://github.com/google/material-design-icons)
  （Copyright Google LLC，Apache License 2.0，与下表的 `material-icons-extended` 同源）。

## Apache License 2.0

全文：[`assets/licenses/Apache-2.0.txt`](app/src/main/assets/licenses/Apache-2.0.txt)（<https://www.apache.org/licenses/LICENSE-2.0>）。

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 |
| --- | --- | --- | --- | --- |
| Accompanist Drawable Painter | `com.google.accompanist:accompanist-drawablepainter` | 0.37.3 | <https://github.com/google/accompanist> | The Android Open Source Project |
| AndroidX Activity | `androidx.activity:activity`, `activity-ktx`, `activity-compose` | 1.13.0 | <https://developer.android.com/jetpack/androidx/releases/activity> | The Android Open Source Project |
| AndroidX CameraX | `androidx.camera:camera-core`, `camera-camera2`, `camera-camera2-pipe`, `camera-common`, `camera-lifecycle`, `camera-video`, `camera-view`；`androidx.camera.featurecombinationquery:featurecombinationquery` 1.7.0；`androidx.camera.viewfinder:viewfinder-core` 1.5.1 | 1.7.0 | <https://developer.android.com/jetpack/androidx/releases/camera> | The Android Open Source Project |
| AndroidX Core | `androidx.core:core`, `core-ktx` | 1.20.0-alpha01 | <https://developer.android.com/jetpack/androidx/releases/core> | The Android Open Source Project |
| AndroidX Core SplashScreen | `androidx.core:core-splashscreen` | 1.2.0 | <https://developer.android.com/jetpack/androidx/releases/core> | The Android Open Source Project |
| AndroidX DataStore | `androidx.datastore:datastore`, `datastore-core`, `datastore-core-okio`, `datastore-preferences`, `datastore-preferences-core`, `datastore-preferences-proto` | 1.3.0 | <https://developer.android.com/jetpack/androidx/releases/datastore> | The Android Open Source Project |
| AndroidX Lifecycle | `androidx.lifecycle:lifecycle-common`, `lifecycle-common-java8`, `lifecycle-livedata`, `lifecycle-livedata-core`, `lifecycle-livedata-core-ktx`, `lifecycle-process`, `lifecycle-runtime`, `lifecycle-runtime-ktx`, `lifecycle-runtime-compose`, `lifecycle-service`, `lifecycle-viewmodel`, `lifecycle-viewmodel-ktx`, `lifecycle-viewmodel-compose`, `lifecycle-viewmodel-savedstate`, `lifecycle-viewmodel-navigation3` | 2.11.1 | <https://developer.android.com/jetpack/androidx/releases/lifecycle> | The Android Open Source Project |
| AndroidX Media3 | `androidx.media3:media3-common`, `media3-container`, `media3-database`, `media3-datasource`, `media3-datasource-okhttp`, `media3-decoder`, `media3-exoplayer`, `media3-exoplayer-dash`, `media3-exoplayer-hls`, `media3-exoplayer-rtsp`, `media3-extractor`, `media3-muxer`, `media3-session`, `media3-ui`；另有 `media3-decoder-ffmpeg` 源码引入到本仓库的 `player-ffmpeg`（原生库见 LGPL 一节） | 1.11.1 | <https://github.com/androidx/media> | The Android Open Source Project |
| AndroidX Navigation 3 | `androidx.navigation3:navigation3-runtime`, `navigation3-ui` | 1.2.2 | <https://developer.android.com/jetpack/androidx/releases/navigation3> | The Android Open Source Project |
| AndroidX Profile Installer | `androidx.profileinstaller:profileinstaller` | 1.4.1 | <https://developer.android.com/jetpack/androidx/releases/profileinstaller> | The Android Open Source Project |
| AndroidX Window | `androidx.window:window`, `window-core` | 1.5.1 | <https://developer.android.com/jetpack/androidx/releases/window> | The Android Open Source Project |
| AndroidX Room | `androidx.room:room-common`, `room-runtime`, `room-ktx` | 2.8.5 | <https://developer.android.com/jetpack/androidx/releases/room> | The Android Open Source Project |
| AndroidX SQLite | `androidx.sqlite:sqlite`, `sqlite-framework` | 2.6.2 | <https://developer.android.com/jetpack/androidx/releases/sqlite> | The Android Open Source Project |
| AndroidX TV Provider | `androidx.tvprovider:tvprovider` | 1.1.0 | <https://developer.android.com/jetpack/androidx/releases/tvprovider> | The Android Open Source Project |
| AndroidX WorkManager | `androidx.work:work-runtime`, `work-runtime-ktx` | 2.12.0 | <https://developer.android.com/jetpack/androidx/releases/work> | The Android Open Source Project |
| AndroidX（其他传递依赖） | `androidx.annotation:annotation` 1.11.0, `annotation-experimental` 1.5.1; `androidx.appcompat:appcompat` / `appcompat-resources` 1.7.1; `androidx.arch.core:core-common` / `core-runtime` 2.2.0; `androidx.autofill:autofill` 1.0.0; `androidx.collection:collection` / `collection-ktx` 1.7.0; `androidx.concurrent:concurrent-futures` / `concurrent-futures-ktx` 1.2.0; `androidx.core:core-backported-fixes` 1.0.0; `androidx.core:core-viewtree` 1.0.0; `androidx.cursoradapter:cursoradapter` 1.0.0; `androidx.customview:customview` / `customview-poolingcontainer` 1.0.0; `androidx.drawerlayout:drawerlayout` 1.0.0; `androidx.emoji2:emoji2` / `emoji2-views-helper` 1.7.0; `androidx.exifinterface:exifinterface` 1.4.2; `androidx.fragment:fragment` 1.5.4; `androidx.graphics:graphics-path` / `graphics-shapes` 1.1.0; `androidx.interpolator:interpolator` 1.0.0; `androidx.loader:loader` 1.0.0; `androidx.media:media` 1.7.0; `androidx.navigationevent:navigationevent` / `navigationevent-compose` 1.2.0; `androidx.recyclerview:recyclerview` 1.3.0; `androidx.resourceinspection:resourceinspection-annotation` 1.0.1; `androidx.savedstate:savedstate` / `savedstate-ktx` / `savedstate-compose` 1.6.0-alpha07; `androidx.startup:startup-runtime` 1.2.0; `androidx.tracing:tracing` / `tracing-ktx` 2.0.5; `androidx.vectordrawable:vectordrawable` / `vectordrawable-animated` 1.1.0; `androidx.versionedparcelable:versionedparcelable` 1.1.1; `androidx.viewpager:viewpager` 1.0.0 | 见坐标 | <https://developer.android.com/jetpack/androidx> | The Android Open Source Project |
| AutoValue Annotations（CameraX 的依赖） | `com.google.auto.value:auto-value-annotations` | 1.6.3 | <https://github.com/google/auto> | Copyright 2013 Google LLC |
| Coil | `io.coil-kt.coil3:coil`, `coil-core`, `coil-compose`, `coil-compose-core`, `coil-network-core`, `coil-network-okhttp` | 3.7.0 | <https://github.com/coil-kt/coil> | Coil Contributors |
| Compose Material 3 | `androidx.compose.material3:material3`, `material3-adaptive-navigation-suite`, `material3-ripple` | 1.6.0-alpha02 | <https://developer.android.com/jetpack/androidx/releases/compose-material3> | The Android Open Source Project |
| Compose Material 3 Adaptive | `androidx.compose.material3.adaptive:adaptive` | 1.3.0 | <https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive> | The Android Open Source Project |
| Compose Multiplatform（JetBrains） | `org.jetbrains.compose.runtime:runtime` / `runtime-saveable`, `org.jetbrains.compose.ui:ui` / `ui-geometry` / `ui-graphics` / `ui-text` / `ui-unit` / `ui-util`, `org.jetbrains.compose.foundation:foundation` / `foundation-layout`, `org.jetbrains.compose.animation:animation` / `animation-core`（1.13.0）；`org.jetbrains.compose.material3:material3` 1.12.0-alpha03；`org.jetbrains.compose.material:material-ripple` 1.12.0-beta01；`org.jetbrains.androidx.lifecycle:lifecycle-common` / `lifecycle-runtime` / `lifecycle-runtime-compose` 2.11.0；`org.jetbrains.androidx.savedstate:savedstate` / `savedstate-compose` 1.3.6 | 1.13.0 | <https://github.com/JetBrains/compose-multiplatform> | JetBrains s.r.o. and respective authors and developers; The Android Open Source Project |
| Dagger（CameraX 的依赖） | `com.google.dagger:dagger` | 2.59 | <https://github.com/google/dagger> | Copyright 2012 The Dagger Authors |
| Error Prone Annotations | `com.google.errorprone:error_prone_annotations` | 2.50.0 | <https://github.com/google/error-prone> | Copyright 2014 The Error Prone Authors |
| Gson | `com.google.code.gson:gson` | 2.15.0 | <https://github.com/google/gson> | Copyright 2008 Google Inc. |
| Guava | `com.google.guava:guava`, `failureaccess` 1.0.2, `listenablefuture` | 33.3.1-android | <https://github.com/google/guava> | The Guava Authors |
| Haze | `dev.chrisbanes.haze:haze`, `haze-blur`, `haze-blur-materials`, `haze-utils` | 2.2.0 | <https://github.com/chrisbanes/haze> | Copyright 2024 Chris Banes |
| J2ObjC Annotations（Guava 的依赖） | `com.google.j2objc:j2objc-annotations` | 3.0.0 | <https://github.com/google/j2objc> | Copyright 2012 Google Inc. |
| Jakarta Dependency Injection / JSR-330（Dagger 的依赖） | `jakarta.inject:jakarta.inject-api` 2.0.1、`javax.inject:javax.inject` 1 | 见坐标 | <https://github.com/jakartaee/inject> | The JSR-330 Expert Group; Eclipse Foundation |
| JetBrains Java Annotations | `org.jetbrains:annotations` | 23.0.0 | <https://github.com/JetBrains/java-annotations> | JetBrains s.r.o. |
| Jetpack Compose | `androidx.compose.runtime:runtime` / `runtime-annotation` / `runtime-retain` / `runtime-saveable`, `androidx.compose.ui:ui` / `ui-geometry` / `ui-graphics` / `ui-text` / `ui-unit` / `ui-util` / `ui-tooling-preview`, `androidx.compose.foundation:foundation` / `foundation-layout`, `androidx.compose.animation:animation` / `animation-core`, `androidx.compose.material:material-ripple` / `material-icons-core` / `material-icons-extended` | BOM 2026.12.00（实际解析：runtime / ui / foundation / animation 1.14.0-alpha02，material-ripple 1.13.1，material-icons 1.7.8） | <https://developer.android.com/jetpack/compose> | The Android Open Source Project |
| JSR-305 注解（Guava 的依赖） | `com.google.code.findbugs:jsr305` | 3.0.2 | <https://github.com/findbugsproject/findbugs> | FindBugs project（POM 声明 Apache-2.0） |
| JSpecify | `org.jspecify:jspecify` | 1.0.0 | <https://jspecify.dev/> | Copyright 2018-2020 The JSpecify Authors |
| Kotlin Standard Library | `org.jetbrains.kotlin:kotlin-stdlib`, `kotlin-stdlib-common` | 2.5.0 | <https://github.com/JetBrains/kotlin> | JetBrains s.r.o. and Kotlin Programming Language contributors |
| kotlinx.atomicfu | `org.jetbrains.kotlinx:atomicfu` | 0.28.0 | <https://github.com/Kotlin/kotlinx-atomicfu> | Copyright 2017 JetBrains s.r.o and respective authors and developers |
| kotlinx.coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-core`, `kotlinx-coroutines-android` | 1.11.0 | <https://github.com/Kotlin/kotlinx.coroutines> | Copyright 2016-2025 JetBrains s.r.o and contributors |
| kotlinx.serialization | `org.jetbrains.kotlinx:kotlinx-serialization-core`, `kotlinx-serialization-json` | 1.13.0 | <https://github.com/Kotlin/kotlinx.serialization> | Copyright 2017-2019 JetBrains s.r.o and respective authors and developers |
| libtorrent4j 依赖的 OpenSSL（静态链接进 `libtorrent4j.so`） | `org.libtorrent4j:libtorrent4j-android-*` | OpenSSL 3.4.0 | <https://www.openssl.org/> | Copyright (c) 1998-2024 The OpenSSL Project Authors |
| Material Color Utilities（MaterialKolor 内置的 Kotlin 移植） | `com.materialkolor:material-color-utilities` | 6.1.0 | <https://github.com/material-foundation/material-color-utilities> | Copyright 2021 Google LLC |
| OkHttp | `com.squareup.okhttp3:okhttp`（Android 上解析为 `okhttp-android`）, `okhttp-dnsoverhttps` | 5.5.1 | <https://square.github.io/okhttp/> | Copyright 2019 Square, Inc. |
| Okio | `com.squareup.okio:okio` | 3.18.2 | <https://square.github.io/okio/> | Copyright 2013 Square, Inc. |
| Poko Annotations | `dev.drewhamilton.poko:poko-annotations` | 0.23.2 | <https://github.com/drewhamilton/Poko> | Copyright 2020 Drew Hamilton |
| QuickJS Wrapper（含 `libquickjs-android-wrapper.so`） | `wang.harlon.quickjs:wrapper-android`, `wrapper-java` | 3.2.3 | <https://github.com/HarlonWang/quickjs-wrapper> | HarlonWang |
| SMBJ | `com.hierynomus:smbj` | 0.15.0 | <https://github.com/hierynomus/smbj> | Copyright (C) 2016 SMBJ Contributors |
| ASN-One（SMBJ 的依赖） | `com.hierynomus:asn-one` | 0.6.0 | <https://github.com/hierynomus/asn-one> | Copyright 2016 Jeroen van Erp |
| ZXing | `com.google.zxing:core` | 3.5.4 | <https://github.com/zxing/zxing> | Copyright ZXing authors |

补充说明：

- Compose Multiplatform 的构件是 Haze、Coil、MaterialKolor 这类多平台库带进来的；在 Android 上它们大多只是转到对应 AndroidX 构件的薄壳。
- Material Icons 的图标图形来自 Google 的 [Material Design Icons](https://github.com/google/material-design-icons)，同为 Apache-2.0。
- AndroidX DataStore 带有原生库 `libdatastore_shared_counter.so`（AOSP，Apache-2.0）。
- `libtorrent4j.so` 静态链接了 OpenSSL 3.4.0（Apache-2.0），libtorrent 与 Boost 见下文 BSD、Boost 两节。
- 运行组件不在安装包里：`libtorrent4j.so`（BT 引擎，`components/torrent`）、`libquickjs-android-wrapper.so`（JS 引擎，`components/quickjs`）、
  `libnode.so`（Node.js 运行时，`components/node`）与 Python 运行时（`components/python`）按 ABI 单独打包，
  发布在 GitHub Releases 的 `components` 标签下，用到时下载；
  它们的 Java 绑定（`org.libtorrent4j:libtorrent4j`、`wang.harlon.quickjs:wrapper-java`）仍在安装包里。
  宿主里的 `com.whl.quickjs.android.QuickJSLoader` 按 `wrapper-android` 的同名类的接口重写，改为加载下载回来的原生库。
- Python 爬虫运行时里的 Apache-2.0 组件（OpenSSL 3.5.9、requests、libc++）列在下文「Python 爬虫运行时」一节。
- Kotlin 标准库中 `kotlin.collections` 的部分实现派生自 GWT（Copyright 2007-08 Google Inc.），无符号数运算派生自 Guava 的 `UnsignedLongs`（Copyright 2011 The Guava Authors），二者同为 Apache-2.0；
  另有两处非 Apache 的派生代码，分别列在下文 BSD 与 Boost 两节。出处见 <https://github.com/JetBrains/kotlin/blob/master/license/README.md>。

### NOTICE 文件

以下组件的上游带有 Apache-2.0 第 4(d) 条所说的 NOTICE 文件，原文如下：

```
kotlinx.coroutines library.
Copyright 2016-2025 JetBrains s.r.o and contributors
```

```
kotlinx.serialization library.
Copyright 2017-2019 JetBrains s.r.o and respective authors and developers
```

```
kotlinx.atoimcfu library.
Copyright 2017 JetBrains s.r.o and respective authors and developers
```

（`atoimcfu` 为上游 NOTICE 原文拼写，照录。）

## GNU Lesser General Public License 2.1 or later

全文：[`assets/licenses/LGPL-2.1.txt`](app/src/main/assets/licenses/LGPL-2.1.txt)。

| 组件 | 位置 | 版本 | 上游 | 版权 |
| --- | --- | --- | --- | --- |
| FFmpeg（音频解码扩展的原生库） | `player-ffmpeg/src/main/jniLibs/<abi>/libffmpegJNI.so`（静态链接 `libavcodec`/`libavutil`/`libswresample`） | 9.0.3（未启用 GPL 组件） | <https://ffmpeg.org/> | Copyright (c) 2000-2026 the FFmpeg developers |
| FSPlayer（ijkplayer 的继任者，在线下发的 `fsplayer` 运行组件） | 组件 APK 里的 `lib/<abi>/libfsplayer.so`（静态链接 FFmpeg） | 1.1.5-asr1 | <https://github.com/debugly/fsplayer> | Copyright (c) 2016 Bilibili; 2020-2026 debugly |

FFmpeg 的源码、构建脚本与 NDK/ABI/decoder 参数见 [`player-ffmpeg/README.md`](player-ffmpeg/README.md)，
按 LGPL-2.1 第 6 条可据此重新编译并替换 `libffmpegJNI.so`。`player-ffmpeg` 里的 Java 代码取自官方
[androidx/media](https://github.com/androidx/media) `1.11.1` 的 `libraries/decoder_ffmpeg`（Apache-2.0，见上表 AndroidX Media3）。

## MIT License

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| MaterialKolor | `com.materialkolor:material-kolor-material3`, `material-kolor-core`, `material-color-utilities` | 6.1.0 | <https://github.com/jordond/MaterialKolor> | Copyright (c) 2026 Jordon de Hoog | [`MIT-MaterialKolor.txt`](app/src/main/assets/licenses/MIT-MaterialKolor.txt) |
| Colormath | `com.github.ajalt.colormath:colormath` | 3.7.1 | <https://github.com/ajalt/colormath> | Copyright 2021 AJ Alt | [`MIT-Colormath.txt`](app/src/main/assets/licenses/MIT-Colormath.txt) |
| jsoup | `org.jsoup:jsoup` | 1.24.1 | <https://jsoup.org/> | Copyright (c) 2009-2026 Jonathan Hedley | [`MIT-jsoup.txt`](app/src/main/assets/licenses/MIT-jsoup.txt) |
| QuickJS（编进 `libquickjs-android-wrapper.so`） | `wang.harlon.quickjs:wrapper-android` | 随 3.2.3 | <https://bellard.org/quickjs/> | Copyright (c) 2017-2021 Fabrice Bellard, Charlie Gordon | [`MIT-QuickJS.txt`](app/src/main/assets/licenses/MIT-QuickJS.txt) |
| Node.js / nodejs-mobile（编进 `libnode.so`，随 Node 运行组件下发） | `components/node`（原生库取自 nodejs-mobile v18.20.4） | 18.20.4 | <https://nodejs.org/>、<https://github.com/nodejs-mobile/nodejs-mobile> | Copyright Node.js contributors | [`MIT-NodeJS.txt`](app/src/main/assets/licenses/MIT-NodeJS.txt) |
| libtorrent4j（含 `libtorrent4j.so`） | `org.libtorrent4j:libtorrent4j`, `libtorrent4j-android-arm`, `-arm64`, `-x86`, `-x86_64` | 2.1.0-35 | <https://github.com/aldenml/libtorrent4j> | Copyright (c) 2018-2025 Alden Torres; Copyright (C) 2016 FrostWire, LLC. | [`MIT-libtorrent4j.txt`](app/src/main/assets/licenses/MIT-libtorrent4j.txt) |
| Bouncy Castle（SMBJ 的依赖） | `org.bouncycastle:bcprov-jdk18on` | 1.87 | <https://www.bouncycastle.org/> | Copyright (c) 2000-2026 The Legion of the Bouncy Castle Inc. | [`MIT-BouncyCastle.txt`](app/src/main/assets/licenses/MIT-BouncyCastle.txt) |
| MBassador（SMBJ 的依赖） | `net.engio:mbassador` | 1.3.2 | <https://github.com/bennidi/mbassador> | Copyright (c) 2012 Benjamin Diedrichsen | [`MIT-MBassador.txt`](app/src/main/assets/licenses/MIT-MBassador.txt) |
| SLF4J API（SMBJ 的依赖） | `org.slf4j:slf4j-api` | 2.0.18 | <https://www.slf4j.org/> | Copyright (c) 2004-2022 QOS.ch Sarl | [`MIT-SLF4J.txt`](app/src/main/assets/licenses/MIT-SLF4J.txt) |
| Checker Framework 注解（Guava 的依赖） | `org.checkerframework:checker-qual` | 3.43.0 | <https://checkerframework.org/> | Copyright 2004-present by the Checker Framework developers | [`MIT-CheckerQual.txt`](app/src/main/assets/licenses/MIT-CheckerQual.txt) |

MaterialKolor 的 POM 同时声明了 MIT（MaterialKolor 自身）和 Apache-2.0（其中移植自 Google Material Color Utilities 的部分，见上一节）；
Colormath 是 MaterialKolor 的传递依赖。两份 MIT 文本都取自各自仓库在对应版本的 `LICENSE`，保留了各自的版权行。

`MIT-NodeJS.txt` 是 Node.js v18.20.4 仓库的 `LICENSE` 原文，除 Node.js 本身的 MIT 外，还包含编进 `libnode.so` 的内置依赖
（V8、libuv、OpenSSL 3.0、zlib 等）各自的许可证全文；nodejs-mobile 是 Node.js 的 Android 分支，使用同一份许可证。

## BSD 3-Clause License

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Protocol Buffers（DataStore 内置的 protobuf-javalite 重打包） | `androidx.datastore:datastore-preferences-external-protobuf` | 1.3.0 | <https://github.com/protocolbuffers/protobuf> | Copyright 2008 Google Inc. | [`BSD-3-Clause-Protobuf.txt`](app/src/main/assets/licenses/BSD-3-Clause-Protobuf.txt) |
| Desugar JDK Libs Configuration（R8 的 API 转换适配类） | `com.android.tools:desugar_jdk_libs_configuration_nio` | 2.1.5 | <https://r8.googlesource.com/r8> | Copyright (c) 2016, the R8 project authors | [`BSD-3-Clause-R8.txt`](app/src/main/assets/licenses/BSD-3-Clause-R8.txt) |
| ThreeTen-BP（Kotlin 标准库 `kotlin.time` 中的派生代码） | `org.jetbrains.kotlin:kotlin-stdlib` | 2.5.0 | <https://github.com/ThreeTen/threetenbp> | Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos | [`BSD-3-Clause-ThreeTenBP.txt`](app/src/main/assets/licenses/BSD-3-Clause-ThreeTenBP.txt) |
| libtorrent（编进 `libtorrent4j.so`） | `org.libtorrent4j:libtorrent4j-android-*` | 2.0（RC_2_0） | <https://github.com/arvidn/libtorrent> | Copyright (c) 2003-2020, Arvid Norberg | [`BSD-3-Clause-libtorrent.txt`](app/src/main/assets/licenses/BSD-3-Clause-libtorrent.txt) |

- DataStore 把 protobuf-javalite 重打包到 `androidx.datastore.preferences.protobuf` 包下；其 POM 声明 BSD-3-Clause，文本取自 protobuf 上游仓库的 `LICENSE`。
- libtorrent 的 `LICENSE` 里还附有它内含代码的声明：puff.c（zlib，Mark Adler）、ed25519（zlib，Orson Peters）、SHA-1 / SHA-256（公有领域）与 Boost 的许可，都在同一个文件里。
- `desugar_jdk_libs_configuration_nio` 的 POM 声明 BSD-3-Clause，文本取自该 jar 内附带的 `LICENSE`。它除了给 D8/L8 的配置外，还带有一批 `java.time` / `java.util` / `java.nio` 的转换适配类，会随脱糖库一起进入 APK。

## Boost Software License 1.0

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Boost Math（Kotlin 标准库中的派生代码） | `org.jetbrains.kotlin:kotlin-stdlib` | 2.5.0 | <https://www.boost.org/> | Copyright Eric Ford & Hubert Holin 2001 | [`BSL-1.0.txt`](app/src/main/assets/licenses/BSL-1.0.txt) |
| Boost（libtorrent 的依赖，编进 `libtorrent4j.so`） | `org.libtorrent4j:libtorrent4j-android-*` | 随 2.1.0-35 | <https://www.boost.org/> | Boost 各库作者 | [`BSL-1.0.txt`](app/src/main/assets/licenses/BSL-1.0.txt) |

Kotlin 标准库的 `kotlin/util/MathJVM.kt`（`asinh` / `acosh` / `atanh` 等）派生自 Boost 的特殊数学函数。

## Mozilla Public License 2.0

| 组件 | 所在构件 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Public Suffix List | `com.squareup.okhttp3:okhttp`（`assets/PublicSuffixDatabase.list`）、`com.google.guava:guava`（`com.google.thirdparty.publicsuffix`） | 随 OkHttp 5.5.1 / Guava 33.3.1 打包 | <https://publicsuffix.org/> | Mozilla Foundation and Public Suffix List contributors | [`MPL-2.0.txt`](app/src/main/assets/licenses/MPL-2.0.txt) |

OkHttp 的 Android 构件把公共后缀列表作为 `PublicSuffixDatabase.list` 放进 APK 的 `assets/`，用于 Cookie 与域名判断；
Guava 里有一份由同一列表生成的数据类（release 构建开启了 R8，未被引用时会被移除）。两者都是未经修改的上游数据，
其源形式可在 <https://publicsuffix.org/list/public_suffix_list.dat> 获取。

## GNU General Public License v2.0 with the Classpath Exception

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Desugar JDK Libs（OpenJDK 子集） | `com.android.tools:desugar_jdk_libs_nio` | 2.1.5 | <https://github.com/google/desugar_jdk_libs> | Oracle and/or its affiliates; Google LLC | [`GPL-2.0-with-classpath-exception.txt`](app/src/main/assets/licenses/GPL-2.0-with-classpath-exception.txt) |

这是 Android Gradle 插件的 core library desugaring（`isCoreLibraryDesugaringEnabled = true`）在 minSdk 24 上补齐 `java.time`、`java.nio.file`
等 API 所用的 OpenJDK 子集，由 L8 编译进 APK。其 POM 声明的许可证为
“GNU General Public License, version 2, with the Classpath Exception”（SPDX：`GPL-2.0-only WITH Classpath-exception-2.0`），
文本取自上游仓库的 `LICENSE`（即 OpenJDK 的 GPLv2 + Classpath Exception 全文）。Classpath Exception 允许它与独立模块链接后，
整个可执行程序按各模块自己的许可证分发；对应源码见上游仓库。

## Python 爬虫运行时（Python 运行组件，Chaquopy）

Python 爬虫由 [Chaquopy](https://chaquo.com/chaquopy/) 在应用内运行。它把 CPython、标准库和下列 pip 包打包进 Python 运行组件
（`components/python`，按 ABI 单独发布、在线下发，不在安装包里）的 `assets/chaquopy/` 与 `lib/<abi>/`（`libpython3.10.so`、`libchaquopy_java.so`、`libcrypto_python.so`、`libssl_python.so`、`libsqlite3_python.so`）。

| 组件 | 版本 | 许可证 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Chaquopy 运行时（`com.chaquo.python`） | 17.2.0 | MIT | <https://github.com/chaquo/chaquopy> | Copyright (c) 2017-2025 Chaquo Ltd and contributors | [`MIT-Chaquopy.txt`](app/src/main/assets/licenses/MIT-Chaquopy.txt) |
| CPython | 3.10.22 | PSF-2.0 | <https://www.python.org/> | Copyright (c) 2001-2025 Python Software Foundation | [`PSF-2.0-CPython.txt`](app/src/main/assets/licenses/PSF-2.0-CPython.txt) |
| libffi、bzip2、XZ Utils、SQLite、OpenSSL 3.5.9（CPython 的原生依赖） | 见文本 | MIT / bzip2-1.0.6 / Public Domain / Public Domain / Apache-2.0 | 见文本 | 见文本 | [`CPython-bundled-libraries.txt`](app/src/main/assets/licenses/CPython-bundled-libraries.txt) |
| requests 2.34.2、urllib3 2.8.0、charset-normalizer 3.5.3、idna 3.21、certifi 2026.11.20、lxml 5.3.0（含 libxml2 2.9.8、libxslt 1.1.32、libc++ 18）、ujson 5.11.0、pyquery 2.1.0、cssselect 1.5.0、cachetools 7.3.6、pycryptodome 3.21.0、beautifulsoup4 4.15.0、soupsieve 2.10、typing_extensions 4.16.0、jsonpath 0.82.2 | 见左 | Apache-2.0 / MIT / BSD-3-Clause / BSD-2-Clause / MPL-2.0 / PSF-2.0，逐包见文本 | PyPI | 见文本 | [`Python-packages.txt`](app/src/main/assets/licenses/Python-packages.txt) |

- requests 带有 Apache-2.0 第 4(d) 条的 NOTICE 文件，原文收在 `Python-packages.txt` 里 requests 一节。
- certifi 的 `cacert.pem`（Mozilla 根证书列表，MPL-2.0）未经修改，源形式见 <https://github.com/certifi/python-certifi>。
- jsonpath 在 PyPI 上只有源码包，Chaquopy 装不了，所以把上游的单个文件 `jsonpath.py` 原样放进了 `components/python/src/main/python/`。

## 设计稿（GitHub Pages 站点，不进 APK）

仓库根目录的 UI 设计稿（`index.html`、`src/`、`assets/`）另外用到以下第三方内容，它们只在设计稿网页里，不会打包进应用：

| 内容 | 位置 | 上游 | 版权 | 许可证 |
| --- | --- | --- | --- | --- |
| Material Color Utilities 0.4.0（jsDelivr 打包的 `@material/material-color-utilities`） | `assets/vendor/mcu.js` | <https://github.com/material-foundation/material-color-utilities> | Copyright 2021 Google LLC | Apache-2.0 |
| kmpalette 取色流程的 JavaScript 移植 | `assets/js/main.js` | <https://github.com/jordond/kmpalette> | Copyright (c) 2023 Jordon de Hoog | MIT |
| Roboto Flex 子集 | `assets/fonts/roboto-flex.woff2` | <https://github.com/googlefonts/roboto-flex> | Copyright 2017 The Roboto Flex Project Authors | OFL-1.1 |
| Noto Serif SC 子集 | `assets/fonts/noto-serif-sc-*.woff2` | <https://github.com/google/fonts/tree/main/ofl/notoserifsc> | Copyright 2012 Google Inc. | OFL-1.1 |
| Material Symbols Rounded 子集 | `assets/fonts/material-symbols-rounded.woff2` | <https://github.com/google/material-design-icons> | Google LLC | Apache-2.0 |

字体子集由 `tools/build.py` 通过 Google Fonts 的子集接口生成。设计稿中的片名、海报、人物与站点名称均为虚构，海报由页面脚本实时绘制。
