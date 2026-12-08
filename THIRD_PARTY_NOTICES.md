# 第三方声明（Third-party notices）

myBox 本身以 **GNU Affero General Public License v3.0**（SPDX：`AGPL-3.0-only`）发布，全文见仓库根目录的 [`LICENSE`](LICENSE)。
Copyright (C) 2026 mytv-android contributors，源码：<https://github.com/mytv-android/myBox>。

本文件列出随 APK 分发的全部第三方组件，按许可证分组。每个许可证的完整文本都打包在应用里的
`app/src/main/assets/licenses/`，在 **我的 → 开源许可与第三方声明** 中可以逐项查看；
那一屏读取的 `app/src/main/assets/licenses/notices.json` 与本文件内容一一对应。

清单来源：`./gradlew :app:dependencies --configuration releaseRuntimeClasspath`（2026-12-08）解析出的全部 `group:artifact`，
加上 `coreLibraryDesugaring` 引入的 `desugar_jdk_libs_nio`。版本号是**实际解析出的版本**，可能高于
`gradle/libs.versions.toml` 里声明的版本（例如 `androidx.core:core-ktx` 声明 1.19.1，被 Material 3 alpha 的约束提升到 1.20.0-alpha01）。
`androidx.compose:compose-bom`、`kotlinx-coroutines-bom`、`kotlinx-serialization-bom` 只是版本对齐用的 POM，不含代码，不列入。
Kotlin Multiplatform 库在 Android 上解析出的 `-android` / `-jvm` 平台构件与其主构件视为同一项。

## 协议实现说明（TVBox）

myBox 依据公开资料与本仓库自己整理的规范 [`TVBox协议与实现规范.md`](TVBox协议与实现规范.md) 实现 TVBox 的配置协议与站点源协议。
TVBoxOS 系客户端（含 TVBox-OS-M3 等，均为 AGPL-3.0）只作为协议行为的参照：
**myBox 没有复制、移植或打包它们的任何源代码**，与它们之间只是「对同一份配置给出相同行为」意义上的兼容。

## 图标与品牌素材

- 启动图标（`res/mipmap-*`、`res/drawable/ic_launcher_*.xml`）、Android TV 横幅（`res/drawable/tv_banner*.xml`）
  和 TCL 桌面应用卡片（`assets/tcl_launcher_card.png`）是本项目自己的美术作品，属于 my 系列品牌，随本项目以 AGPL-3.0 发布。
- 横幅上的 “myBox” 字样是用 [Google Sans Flex](https://github.com/googlefonts/googlesans-flex)
  （Copyright 2025 The Google Sans Flex Project Authors，SIL Open Font License 1.1）排版后转成的矢量轮廓。
  **APK 里不包含任何字体文件**，只有转好的路径数据。

## Apache License 2.0

全文：[`assets/licenses/Apache-2.0.txt`](app/src/main/assets/licenses/Apache-2.0.txt)（<https://www.apache.org/licenses/LICENSE-2.0>）。

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 |
| --- | --- | --- | --- | --- |
| Accompanist Drawable Painter | `com.google.accompanist:accompanist-drawablepainter` | 0.37.3 | <https://github.com/google/accompanist> | The Android Open Source Project |
| AndroidX Activity | `androidx.activity:activity`, `activity-ktx`, `activity-compose` | 1.13.0 | <https://developer.android.com/jetpack/androidx/releases/activity> | The Android Open Source Project |
| AndroidX Core | `androidx.core:core`, `core-ktx` | 1.20.0-alpha01 | <https://developer.android.com/jetpack/androidx/releases/core> | The Android Open Source Project |
| AndroidX Core SplashScreen | `androidx.core:core-splashscreen` | 1.2.0 | <https://developer.android.com/jetpack/androidx/releases/core> | The Android Open Source Project |
| AndroidX DataStore | `androidx.datastore:datastore`, `datastore-core`, `datastore-core-okio`, `datastore-preferences`, `datastore-preferences-core`, `datastore-preferences-proto` | 1.3.0 | <https://developer.android.com/jetpack/androidx/releases/datastore> | The Android Open Source Project |
| AndroidX Lifecycle | `androidx.lifecycle:lifecycle-common`, `lifecycle-common-java8`, `lifecycle-livedata-core`, `lifecycle-process`, `lifecycle-runtime`, `lifecycle-runtime-ktx`, `lifecycle-runtime-compose`, `lifecycle-viewmodel`, `lifecycle-viewmodel-ktx`, `lifecycle-viewmodel-compose`, `lifecycle-viewmodel-savedstate`, `lifecycle-viewmodel-navigation3` | 2.11.1 | <https://developer.android.com/jetpack/androidx/releases/lifecycle> | The Android Open Source Project |
| AndroidX Media3 | `androidx.media3:media3-common`, `media3-container`, `media3-database`, `media3-datasource`, `media3-datasource-okhttp`, `media3-decoder`, `media3-exoplayer`, `media3-exoplayer-dash`, `media3-exoplayer-hls`, `media3-extractor`, `media3-ui` | 1.11.1 | <https://github.com/androidx/media> | The Android Open Source Project |
| AndroidX Navigation 3 | `androidx.navigation3:navigation3-runtime`, `navigation3-ui` | 1.2.2 | <https://developer.android.com/jetpack/androidx/releases/navigation3> | The Android Open Source Project |
| AndroidX Profile Installer | `androidx.profileinstaller:profileinstaller` | 1.4.1 | <https://developer.android.com/jetpack/androidx/releases/profileinstaller> | The Android Open Source Project |
| AndroidX Window | `androidx.window:window`, `window-core` | 1.5.1 | <https://developer.android.com/jetpack/androidx/releases/window> | The Android Open Source Project |
| AndroidX WorkManager | `androidx.work:work-runtime`, `work-runtime-ktx` | 2.12.0 | <https://developer.android.com/jetpack/androidx/releases/work> | The Android Open Source Project |
| AndroidX（其他传递依赖） | `androidx.annotation:annotation` 1.11.0, `annotation-experimental` 1.5.1; `androidx.appcompat:appcompat-resources` 1.7.1; `androidx.arch.core:core-common` / `core-runtime` 2.2.0; `androidx.autofill:autofill` 1.0.0; `androidx.collection:collection` / `collection-ktx` 1.7.0; `androidx.concurrent:concurrent-futures` 1.2.0; `androidx.core:core-viewtree` 1.0.0; `androidx.customview:customview` / `customview-poolingcontainer` 1.0.0; `androidx.emoji2:emoji2` 1.7.0; `androidx.exifinterface:exifinterface` 1.4.2; `androidx.graphics:graphics-path` / `graphics-shapes` 1.1.0; `androidx.interpolator:interpolator` 1.0.0; `androidx.navigationevent:navigationevent` / `navigationevent-compose` 1.2.0; `androidx.recyclerview:recyclerview` 1.3.0; `androidx.savedstate:savedstate` / `savedstate-ktx` / `savedstate-compose` 1.6.0-alpha07; `androidx.startup:startup-runtime` 1.2.0; `androidx.tracing:tracing` / `tracing-ktx` 2.0.5; `androidx.vectordrawable:vectordrawable` / `vectordrawable-animated` 1.1.0; `androidx.versionedparcelable:versionedparcelable` 1.1.1 | 见坐标 | <https://developer.android.com/jetpack/androidx> | The Android Open Source Project |
| Coil | `io.coil-kt.coil3:coil`, `coil-core`, `coil-compose`, `coil-compose-core`, `coil-network-core`, `coil-network-okhttp` | 3.7.0 | <https://github.com/coil-kt/coil> | Coil Contributors |
| Compose Material 3 | `androidx.compose.material3:material3`, `material3-adaptive-navigation-suite`, `material3-ripple` | 1.6.0-alpha02 | <https://developer.android.com/jetpack/androidx/releases/compose-material3> | The Android Open Source Project |
| Compose Material 3 Adaptive | `androidx.compose.material3.adaptive:adaptive` | 1.3.0 | <https://developer.android.com/jetpack/androidx/releases/compose-material3-adaptive> | The Android Open Source Project |
| Compose Multiplatform（JetBrains） | `org.jetbrains.compose.runtime:runtime` / `runtime-saveable`, `org.jetbrains.compose.ui:ui` / `ui-geometry` / `ui-graphics` / `ui-text` / `ui-unit` / `ui-util`, `org.jetbrains.compose.foundation:foundation` / `foundation-layout`, `org.jetbrains.compose.animation:animation` / `animation-core`（1.13.0）；`org.jetbrains.compose.material3:material3` 1.12.0-alpha03；`org.jetbrains.compose.material:material-ripple` 1.12.0-beta01；`org.jetbrains.androidx.lifecycle:lifecycle-common` / `lifecycle-runtime` / `lifecycle-runtime-compose` 2.11.0；`org.jetbrains.androidx.savedstate:savedstate` / `savedstate-compose` 1.3.6 | 1.13.0 | <https://github.com/JetBrains/compose-multiplatform> | JetBrains s.r.o. and respective authors and developers; The Android Open Source Project |
| Guava | `com.google.guava:guava`, `failureaccess` 1.0.2, `listenablefuture` | 33.3.1-android | <https://github.com/google/guava> | The Guava Authors |
| Haze | `dev.chrisbanes.haze:haze`, `haze-blur`, `haze-blur-materials`, `haze-utils` | 2.2.0 | <https://github.com/chrisbanes/haze> | Copyright 2024 Chris Banes |
| JetBrains Java Annotations | `org.jetbrains:annotations` | 23.0.0 | <https://github.com/JetBrains/java-annotations> | JetBrains s.r.o. |
| Jetpack Compose | `androidx.compose.runtime:runtime` / `runtime-annotation` / `runtime-retain` / `runtime-saveable`, `androidx.compose.ui:ui` / `ui-geometry` / `ui-graphics` / `ui-text` / `ui-unit` / `ui-util` / `ui-tooling-preview`, `androidx.compose.foundation:foundation` / `foundation-layout`, `androidx.compose.animation:animation` / `animation-core`, `androidx.compose.material:material-ripple` / `material-icons-core` / `material-icons-extended` | BOM 2026.12.00（实际解析：runtime / ui / foundation / animation 1.14.0-alpha02，material-ripple 1.13.1，material-icons 1.7.8） | <https://developer.android.com/jetpack/compose> | The Android Open Source Project |
| JSpecify | `org.jspecify:jspecify` | 1.0.0 | <https://jspecify.dev/> | Copyright 2018-2020 The JSpecify Authors |
| Kotlin Standard Library | `org.jetbrains.kotlin:kotlin-stdlib`, `kotlin-stdlib-common` | 2.5.0 | <https://github.com/JetBrains/kotlin> | JetBrains s.r.o. and Kotlin Programming Language contributors |
| kotlinx.atomicfu | `org.jetbrains.kotlinx:atomicfu` | 0.28.0 | <https://github.com/Kotlin/kotlinx-atomicfu> | Copyright 2017 JetBrains s.r.o and respective authors and developers |
| kotlinx.coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-core`, `kotlinx-coroutines-android` | 1.11.0 | <https://github.com/Kotlin/kotlinx.coroutines> | Copyright 2016-2025 JetBrains s.r.o and contributors |
| kotlinx.serialization | `org.jetbrains.kotlinx:kotlinx-serialization-core`, `kotlinx-serialization-json` | 1.13.0 | <https://github.com/Kotlin/kotlinx.serialization> | Copyright 2017-2019 JetBrains s.r.o and respective authors and developers |
| Material Color Utilities（MaterialKolor 内置的 Kotlin 移植） | `com.materialkolor:material-color-utilities` | 6.1.0 | <https://github.com/material-foundation/material-color-utilities> | Copyright 2021 Google LLC |
| OkHttp | `com.squareup.okhttp3:okhttp`（Android 上解析为 `okhttp-android`） | 5.5.1 | <https://square.github.io/okhttp/> | Copyright 2019 Square, Inc. |
| Okio | `com.squareup.okio:okio` | 3.18.2 | <https://square.github.io/okio/> | Copyright 2013 Square, Inc. |
| Poko Annotations | `dev.drewhamilton.poko:poko-annotations` | 0.23.2 | <https://github.com/drewhamilton/Poko> | Copyright 2020 Drew Hamilton |

补充说明：

- Compose Multiplatform 的构件是 Haze、Coil、MaterialKolor 这类多平台库带进来的；在 Android 上它们大多只是转到对应 AndroidX 构件的薄壳。
- Material Icons 的图标图形来自 Google 的 [Material Design Icons](https://github.com/google/material-design-icons)，同为 Apache-2.0。
- AndroidX DataStore 带有原生库 `libdatastore_shared_counter.so`（AOSP，Apache-2.0）。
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

## MIT License

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| MaterialKolor | `com.materialkolor:material-kolor-material3`, `material-kolor-core`, `material-color-utilities` | 6.1.0 | <https://github.com/jordond/MaterialKolor> | Copyright (c) 2026 Jordon de Hoog | [`MIT-MaterialKolor.txt`](app/src/main/assets/licenses/MIT-MaterialKolor.txt) |
| Colormath | `com.github.ajalt.colormath:colormath` | 3.7.1 | <https://github.com/ajalt/colormath> | Copyright 2021 AJ Alt | [`MIT-Colormath.txt`](app/src/main/assets/licenses/MIT-Colormath.txt) |

MaterialKolor 的 POM 同时声明了 MIT（MaterialKolor 自身）和 Apache-2.0（其中移植自 Google Material Color Utilities 的部分，见上一节）；
Colormath 是 MaterialKolor 的传递依赖。两份 MIT 文本都取自各自仓库在对应版本的 `LICENSE`，保留了各自的版权行。

## BSD 3-Clause License

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Protocol Buffers（DataStore 内置的 protobuf-javalite 重打包） | `androidx.datastore:datastore-preferences-external-protobuf` | 1.3.0 | <https://github.com/protocolbuffers/protobuf> | Copyright 2008 Google Inc. | [`BSD-3-Clause-Protobuf.txt`](app/src/main/assets/licenses/BSD-3-Clause-Protobuf.txt) |
| Desugar JDK Libs Configuration（R8 的 API 转换适配类） | `com.android.tools:desugar_jdk_libs_configuration_nio` | 2.1.5 | <https://r8.googlesource.com/r8> | Copyright (c) 2016, the R8 project authors | [`BSD-3-Clause-R8.txt`](app/src/main/assets/licenses/BSD-3-Clause-R8.txt) |
| ThreeTen-BP（Kotlin 标准库 `kotlin.time` 中的派生代码） | `org.jetbrains.kotlin:kotlin-stdlib` | 2.5.0 | <https://github.com/ThreeTen/threetenbp> | Copyright (c) 2007-present, Stephen Colebourne & Michael Nascimento Santos | [`BSD-3-Clause-ThreeTenBP.txt`](app/src/main/assets/licenses/BSD-3-Clause-ThreeTenBP.txt) |

- DataStore 把 protobuf-javalite 重打包到 `androidx.datastore.preferences.protobuf` 包下；其 POM 声明 BSD-3-Clause，文本取自 protobuf 上游仓库的 `LICENSE`。
- `desugar_jdk_libs_configuration_nio` 的 POM 声明 BSD-3-Clause，文本取自该 jar 内附带的 `LICENSE`。它除了给 D8/L8 的配置外，还带有一批 `java.time` / `java.util` / `java.nio` 的转换适配类，会随脱糖库一起进入 APK。

## Boost Software License 1.0

| 组件 | Maven 坐标 | 版本 | 上游 | 版权 | 许可证文本 |
| --- | --- | --- | --- | --- | --- |
| Boost Math（Kotlin 标准库中的派生代码） | `org.jetbrains.kotlin:kotlin-stdlib` | 2.5.0 | <https://www.boost.org/> | Copyright Eric Ford & Hubert Holin 2001 | [`BSL-1.0.txt`](app/src/main/assets/licenses/BSL-1.0.txt) |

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
