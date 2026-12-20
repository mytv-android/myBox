<p align="center">
  <img src="docs/images/banner.png" alt="myBox" width="100%">
</p>

# myBox

兼容 TVBox 配置协议的影视聚合播放器，同时接入 Emby / Jellyfin、SMB 共享与 WebDAV 网盘，并能把 NAS 上的视频刮削成影视库。
同一个安装包跑在手机、平板、折叠屏和 Android TV 上，最低 Android 7.0（minSdk 24）。

本仓库目前包含：

- **Android 应用**：Kotlin + Jetpack Compose，Material 3 Expressive、MaterialKolor 取色、Navigation 3 预测性返回、Media3 播放。按设计稿 S01–S24 实现：
  - **点播**：TVBox 配置（多仓、base64、图片内嵌）、type 0 / 1 苹果 CMS 与 jar / JS / Python 爬虫站点、筛选、聚合搜索、同名换源、
    解析与网页嗅探、观看记录、收藏、追更、离线缓存，以及磁力 / 种子 / 迅雷链接边下边播；
  - **直播**：M3U / TXT 频道表、XMLTV 节目单、回看与时移；
  - **媒体库**：Emby / Jellyfin、SMB、WebDAV / Alist 网盘，把 NAS 上的视频刮削成影视库（NFO 回写）；
  - **播放器**：倍速、画面比例、字幕与音轨、弹幕、外部播放器、画中画、桌面折叠悬停模式；
  - **投屏与远程**：DLNA 投屏与接收、手机遥控、局域网推送与传文件；
  - **其它**：设置、备份恢复与同步、反馈与崩溃报告、桌面小部件与快捷方式、应用内更新。
- **UI 设计稿（征求意见稿 v0.7）**：<https://mytv-android.github.io/myBox/>
  覆盖手机、平板、电视、折叠屏与双屏设备，基于 Material 3 Expressive、Haze 模糊材质与封面动态取色；
  v0.6 首页改为沉浸式，海报上不放任何控件，推荐、热门电影等频道放在 Hero 下方，「发现」并入首页，切源移到「我的 › 片源」；
  v0.7 视觉改为「氛围底 + 玻璃面板 + Haze 浮层」三层，大标题、大片名、更宽的留白。
  本地预览直接打开 `index.html` 即可；改了 `src/` 后运行 `python tools/build.py` 重新生成。
- **《TVBox 协议与实现规范》**：[`TVBox协议与实现规范.md`](TVBox协议与实现规范.md)，设计稿中的每个界面元素都能在这里找到对应字段。
- **`mybox://` 链接协议**：[`docs/mybox-link-protocol.md`](docs/mybox-link-protocol.md)，通过 `mybox://import?...` 一条链接导入点播配置、直播源、Conflux 扩展与订阅、Emby / Jellyfin、WebDAV / AList / SMB 和网盘凭据。

## 下载

每次推送到 `main` 都由 GitHub Actions 构建并发布到 [Releases](https://github.com/mytv-android/myBox/releases)：
四个单 ABI 包 `myBox-1.1.<构建号>-<ABI>.apk`（`arm64-v8a`、`armeabi-v7a`、`x86`、`x86_64`，不再出通用包），包名都是 `com.github.mytv.box`：
多数手机选 `arm64-v8a`，32 位系统的电视盒子选 `armeabi-v7a`。`dev` 分支的构建发布为预发布版本。
应用内「我的 → 关于 myBox」可以检查更新：按正在运行的 ABI 下载对应的包，校验 SHA-256 后交给系统安装。

Python 运行时（Chaquopy）、BT 引擎（libtorrent）、JS 引擎（QuickJS）不在安装包里，按 ABI 单独打包，发布在
[`components`](https://github.com/mytv-android/myBox/releases/tag/components) 标签下（清单 `components.json`）。
第一次打开 .py / JS 站点或播放磁力时自动下载本机 ABI 的那一份，按清单校验 SHA-256 后加载；
也可以在「设置 → 数据 → 运行组件」里提前下载、更新或删除。

## 图标与横幅

属于 my 系列（mytv-android 组织）的统一图形语言：同一块圆角屏幕，屏幕里是一只带盖的收纳盒，盒身镂空一个播放键；底色是设计稿的品牌种子色「丝绒红」#9C2C2C。

| 启动器图标 | Android TV 横幅（320 × 180dp） | TCL 灵控桌面卡片（306 × 196） |
|:-:|:-:|:-:|
| <img src="docs/images/icon.png" width="128" alt="myBox 图标"> | <img src="docs/images/banner.png" width="320" alt="myBox TV 横幅"> | <img src="docs/images/tcl_card@2x.png" width="306" alt="myBox TCL 卡片"> |

- 自适应图标（含主题图标单色层）与 TV 横幅都是矢量：`app/src/main/res/drawable/ic_launcher_*.xml`、`tv_banner.xml`；横幅文字已转成路径，不依赖设备字体。
- TCL 卡片：`app/src/main/assets/tcl_launcher_card.png`，由 `MainActivity` 的 `beidouui_icon` meta-data 指向。

## 提意见

设计稿每个界面标题旁都有「对这一屏提意见」，会新建一条带界面编号的 [Issue](https://github.com/mytv-android/myBox/issues)。
附录里的「待讨论问题」可以直接回复编号，例如「Q3 同意」。

## 目录

```
app/                  Android 应用：界面、播放器、配置与数据、媒体库、投屏、应用内更新
tvbox/                TVBox 协议层：配置解析、苹果 CMS 站点、选集、解析与嗅探规则、直播与节目单、弹幕（纯 Kotlin/JVM）
spider/               jar（dex）与 JS（QuickJS）爬虫的宿主，含 catvod SDK 兼容层
components/           运行组件，按 ABI 单独打包、在线下发：python（Chaquopy + pyramid 适配）、torrent（libtorrent 原生库）、
                      quickjs（QuickJS 原生库）；版本与 revision 在 components/components.properties
media/                媒体库协议：Emby / Jellyfin、SMB、WebDAV、Alist，刮削与 NFO（纯 Kotlin/JVM）
torrent/              磁力 / 种子边下边播（libtorrent4j）
server/               应用内本地 HTTP 服务：爬虫代理、种子与 SMB 流、Range 响应（纯 Kotlin/JVM）
remote/               DLNA 投屏与接收、遥控协议、局域网传文件（纯 Kotlin/JVM）
tools/mock/           本机联调用的假站点：苹果 CMS、解析、直播、BT 种子、Python / JS 爬虫与运行组件（python tools/mock/server.py）
tools/components.py   运行组件的发布工具：算出要构建的组件、收集 APK 并合并 components.json（CI 与本地联调共用）
.github/workflows/    CI：单元测试 → 构建签名 → 发布 Releases 与 update.json
index.html            设计稿构建产物（GitHub Pages 直接发布）
src/index.src.html    设计稿主模板
src/sections/         各章节与界面（S01–S24，back.html 为 2.7 预测性返回）
assets/               设计稿的样式、脚本、自托管字体子集
tools/build.py        拼装 index.html，--fonts 时重新生成字体子集
docs/images/          README 用的横幅、图标与 TCL 卡片预览
```

## 构建

需要 JDK 17 以上（推荐 21）和 Android SDK 37。

```bash
./gradlew test                                 # 全部模块的单元测试
./gradlew :app:assembleDebug                   # 调试包（包名 com.github.mytv.box.debug，可与正式版共存）
./gradlew :app:assembleRelease                 # 发布包；没有 signing.properties 时用 debug 签名
./gradlew :components:python:assembleArm64Release   # 某个运行组件的某个 ABI（flavor：armv7 / arm64 / x86 / x86_64）
```

构建 Python 组件需要 PATH 上有 Python 3.10（Chaquopy 用它下载 pip 轮子），或用 `-Pmybox.buildPython=<命令>` 指定。

本机联调运行组件（模拟器里访问 `10.0.2.2`）：

```bash
./gradlew :components:python:assembleX86_64Debug :components:torrent:assembleX86_64Debug :components:quickjs:assembleX86_64Debug
./gradlew -q componentsInfo > build/components-info.json
python tools/components.py collect --info build/components-info.json --ids python torrent quickjs     --build-type debug --abis x86_64 --out build/mock-components/components
python tools/mock/server.py                    # /components/ 下发上面收集的组件
./gradlew :app:assembleDebug -Pmybox.componentsUrl=http://10.0.2.2:8800/components/
```

正式签名只存在于 CI 的 secrets（`SIGNING_PROPERTIES`、`SIGN_KEY`，均为 base64），仓库里不放签名文件。

## 设计稿本地预览

```bash
python tools/build.py            # 拼装 index.html
python tools/build.py --fonts    # 改了文案或图标后，重新生成字体子集
python -m http.server 8765       # 打开 http://127.0.0.1:8765/
```

设计稿中的片名、海报、人物与站点名称均为虚构，海报由页面脚本实时绘制。

## 许可

myBox 以 [GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）开源。
第三方组件及其许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)，应用内「我的 → 开源许可与第三方声明」可以查看全文。

myBox 只实现 TVBox 的配置与站点协议，不提供、不托管任何影视内容；所有片源都来自用户自己添加的配置。
