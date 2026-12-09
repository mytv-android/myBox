# player-ffmpeg

`androidx.media3.decoder.ffmpeg` 的音频解码扩展，让 ExoPlayer 在设备 MediaCodec 不支持时用 FFmpeg 解码
AAC / MP3 / AC3 / E-AC3 / TrueHD / DTS / Vorbis / Opus / FLAC / ALAC / AMR / G.711。

## 来源

* Java 源码：[androidx/media](https://github.com/androidx/media) `1.11.1` 标签的
  `libraries/decoder_ffmpeg/src/main/java`，原样拷贝，未改代码（Apache-2.0）。
  只保留音频部分，没有拷贝同目录的 `ExperimentalFfmpegVideoRenderer.java`。
* 原生库 `libffmpegJNI.so`：`libraries/decoder_ffmpeg/src/main/jni` 的 `ffmpeg_jni.cc` + 官方
  `build_ffmpeg.sh`，对 [FFmpeg](https://ffmpeg.org/) `release/9.0`（9.0.3，commit `705a6ef`）做静态链接。
  FFmpeg 未启用 GPL 组件，按 LGPL-2.1-or-later 使用（见根目录 `THIRD_PARTY_NOTICES.md`）。
* 预编译参数：NDK 29.0.14206865，`ANDROID_ABI=24`，`HOST_PLATFORM=windows-x86_64`，4 个 ABI；
  decoders：`aac ac3 eac3 truehd dca vorbis opus amrnb amrwb flac alac pcm_mulaw pcm_alaw mp3`。

`src/main/jniLibs/<abi>/libffmpegJNI.so` 是构建产物，直接随包打入；CI 不需要 NDK。

## 重新构建

1. 取官方 media3 1.11.1 的 `libraries/decoder_ffmpeg`，把 FFmpeg 6.0 源码放到 `src/main/jni/ffmpeg`。
2. 在 `src/main/jni` 下按 README 跑 `build_ffmpeg.sh <module>/src/main <NDK> windows-x86_64 24 <decoders...>`
   （Windows 上要用 MSYS2 的 bash/make，`TMPDIR` 指到普通目录，FFmpeg 源码必须保持 LF）。
   FFmpeg 9 已移除 libpostproc，脚本里的 `--disable-postproc` 要删掉才能配置。
3. 用 NDK 的 CMake 工具链分别编译 `src/main/jni/CMakeLists.txt`，把产出的
   `libffmpegJNI.so` 按 ABI 复制到本模块的 `src/main/jniLibs/<abi>/`。
