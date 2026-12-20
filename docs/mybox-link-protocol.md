# myBox `mybox://` 链接协议

`mybox://` 是 myBox 的深链接协议。除了既有的页面跳转（`play`、`detail`、`search`、`live`、`settings` 等），
本协议用 `mybox://import` 让一条链接直接导入**一个**来源：

- 点播配置（TVBox 单仓 / 多仓 / Node 源 / `;pk;` 加密配置）
- 直播源（M3U / TXT 频道列表）
- Conflux 扩展包与订阅
- Emby / Jellyfin 媒体服务器账号
- WebDAV、AList、SMB 共享
- 网盘账号凭据（夸克、UC、百度、阿里云盘、115、123 等）

解析器在 `app/src/main/java/com/github/mytv/box/share/ImportLinks.kt`，确认面板在
`ui/share/ImportSheet.kt`，导入执行在 `ui/share/ImportRunner.kt`。

## 1. 链接格式

```
mybox://import?type=<来源类型>&url=<地址>[&name=<名称>][&其他参数]
```

- scheme 固定为 `mybox`，动作固定为 `import`（大小写不敏感）。
- 参数值按 UTF-8 做百分号编码；**空格建议写成 `%20`**，值里的字面 `+` 必须写成 `%2B`
  （解析时 `URLDecoder` 会把未编码的 `+` 当成空格）。
- 每条链接只导入一个来源。
- 也接受路径写法 `mybox://import/<类型>?url=...`，等价于 `?type=<类型>`；同时出现时以 `type` 参数为准。
- 未知参数会被忽略（方便以后加字段）；未知 `type` 直接报错，不做任何写入。
- 链接长度上限 16 KB；`url` 上限 8 KB；`credential` / `password` / `token` 上限 8 KB；`name` 最多 80 个字符。

示例：

```
mybox://import?type=vod&url=https%3A%2F%2Fcfg.example.com%2Ftv.json&name=%E6%98%9F%E6%B2%B3%E4%BB%93
```

## 2. 来源类型与参数

| `type` | 含义 | 别名 | 必填 | 可选 |
|---|---|---|---|---|
| `vod` | TVBox 点播配置 | `config`、`repo`、`tvbox` | `url` | `name` |
| `live` | 直播源（M3U / TXT） | `m3u`、`iptv` | `url` | `name` |
| `conflux` | Conflux 扩展包（.js） | `extension`、`package` | `url` | — |
| `conflux-sub` | Conflux 订阅目录 | `conflux-subscription`、`subscription`、`sub` | `url` | — |
| `emby` | Emby / Jellyfin 账号 | `jellyfin`、`mediaserver` | `url`、`username` | `password` |
| `webdav` | WebDAV | `dav` | `url` | `username`、`password`、`name` |
| `alist` | AList | — | `url` | `path`、`username`、`password`、`token`、`name` |
| `smb` | SMB 共享 | `samba` | `url`（或 `host`+`share`） | `name`、`port`、`username`、`password`、`domain`、`share`、`path`、`guest`、`encrypt`、`smb1`、`encoding` |
| `netdisk` | 网盘账号凭据 | `pan` | `drive`、`credential`（或 `cookie` / `token`） | — |

### 2.1 `vod` 点播配置

`url` 必须是 `http://` 或 `https://` 地址，保留 `;pk;` 密钥、多仓订阅、`index.js.md5` Node 源等既有写法。

```
mybox://import?type=vod&url=https%3A%2F%2Fcfg.example.com%2Ftv.json%3Bpk%3Bmy-secret&name=%E6%98%9F%E6%B2%B3
```

导入行为：加入仓库列表并切换加载（与「添加仓库」相同）。`name` 留空时用域名作名称。

### 2.2 `live` 直播源

`url` 是 M3U / TXT 频道列表（或带 `lives` 的配置）。

```
mybox://import?type=live&url=https%3A%2F%2Flive.example.com%2Fiptv.m3u&name=%E7%94%B5%E8%A7%86
```

导入行为：加入用户直播源并切换到它（不会覆盖当前点播配置自带的直播源）。

### 2.3 `conflux` / `conflux-sub`

```
mybox://import?type=conflux&url=https%3A%2F%2Fext.example.com%2Fdemo.js
mybox://import?type=conflux-sub&url=https%3A%2F%2Fext.example.com%2Fcatalog.json
```

- `conflux`：下载并安装扩展包，成功后进入该扩展包详情页（可补填设置 / 参数）。
- `conflux-sub`：拉取订阅目录并自动安装其中尚未安装的扩展包，成功后进入「扩展」页。

### 2.4 `emby`（Emby / Jellyfin）

```
mybox://import?type=emby&url=http%3A%2F%2F192.168.1.10%3A8096&username=lin&password=your-password
```

`url` 必须带 `http(s)://`（可带端口和子路径，例如 `https://media.example.com/jellyfin`）。导入时先探测服务器，
再以用户名密码登录；成功后保存账号（令牌加密落盘）并设为当前账号，进入媒体库。`password` 可以为空（无密码账号）。

### 2.5 `webdav` / `alist`

```
mybox://import?type=webdav&url=https%3A%2F%2Fnas.example.com%3A5006%2Fdav%2F&username=lin&password=your-password&name=%E5%AE%B6%E9%87%8C%E7%9A%84NAS
mybox://import?type=alist&url=http%3A%2F%2F192.168.1.10%3A5244&path=%2F%E9%98%BF%E9%87%8C%E5%88%86%E4%BA%AB&username=lin&password=your-password
```

导入前会实际列一次根目录（`testWebDav` / `testAList`），连接失败就不保存；成功后写入「网盘与 NAS」并打开该位置。
链接按给出的 `url` 原样保存，不会自动补端口；非默认端口请写全（例如 `http://192.168.1.10:5005`）。
AList 的 `token` 可直接代替用户名密码。

### 2.6 `smb`

推荐用一个 `url` 表达完整地址（用户、密码、端口、共享、子路径都在 `smb://` 里，整体做百分号编码）：

```
mybox://import?type=smb&url=smb%3A%2F%2Flin%3Apass%40word%40192.168.1.10%2F%E5%BD%B1%E8%A7%86%2F%E7%94%B5%E5%BD%B1&name=%E5%AE%B6%E9%87%8CNAS
```

`url` 的写法与 `SmbLocation.parse` 一致：

```
smb://[域;][用户[:密码]@]主机[:端口]/共享[/子路径]
```

也可以把字段拆到查询参数：`host` + `share`（必填其一），可选 `path`、`port`、`username`、`password`、`domain`。
以下布尔开关取 `true` / `false`（也认 `1/0`、`yes/no`、`on/off`）：

- `guest`：访客登录
- `encrypt`：强制加密传输
- `smb1`：使用 SMB1（老设备）

`encoding` 只能是 `UTF-8`、`GBK`、`GB18030`、`Big5`（仅 SMB1 有意义）。

导入时会先连接设备并列出共享，确认目标共享存在后才保存；成功后进入该共享目录。

### 2.7 `netdisk` 网盘凭据

```
mybox://import?type=netdisk&drive=quark&credential=__pus%3D...%3B__puus%3D...
```

`drive` 取值为 `NetdiskDrive.key`：

`quark`、`uc`、`baidu`、`ali`、`115`、`pikpak`、`thunder`、`189`、`139`、`123`。

`credential` 与「网盘与配置中心 → 填 Cookie」接受的格式一致，导入前用 `NetdiskCredentials.normalize` 校验并规范化：

- 夸克 / UC：需要 `__pus` 或 `__puus`
- 百度：需要 `BDUSS`
- 阿里云盘：`refresh_token`（规范化成 `ali_token=…`）
- 其余：不能是空值、网址或「未登录」占位符

导入后加密保存在本机，并按现有「登录后自动同步」设置写入爬虫目录；成功后进入网盘与配置中心。

## 3. 确认与安全边界

导入链接是**外部输入**，协议按不可信输入处理：

1. **必须先确认。** 任何 `mybox://import` 都只弹确认面板，不直接写入。面板展示：类型、名称、脱敏后的地址、
   账号概况和风险提示；用户点「确认导入」后才真正调用各仓库的写入方法。
2. **地址协议白名单。** 网络来源只接受 `http://` 与 `https://`；SMB 只接受 `smb://` 形式。拒绝 `file://`、
   `content://`、`clan://`、`javascript:`、`data:` 等地址。
3. **http(s) 地址里不允许夹带账号密码。** `https://user:pass@host/...` 会被拒绝，请改用 `username` / `password` 参数；
   SMB 例外（`smb://user:pass@host/...` 本身是 SMB URL 的一部分）。
4. **敏感信息不展示、不进日志。**
   - 确认面板里 `;pk;` 密钥和常见敏感查询参数（`token`、`password`、`api_key`、`sig` 等）显示为 `••••••`；
   - SMB 只显示不含账号密码的 `location.displayUrl()`；
   - 网盘凭据完全不显示；
   - 密码、Cookie、令牌不写入应用日志；落盘时沿用既有加密（Android Keystore AES-GCM）。
5. **含凭据的链接本身就是秘密。** 确认面板对带账号密码 / Cookie 的链接额外提示「不要再转发」；网盘 Cookie / token
   等同于账号登录凭据，提示只在可信的私聊里使用。协议不提供短链服务，也不自动把导入链接上传到任何地方。
6. **会执行代码的来源单独说明。**
   - `vod`：配置里可能带爬虫 JAR / JS / Python 和解析接口；
   - `conflux` / `conflux-sub`：扩展包是在本机运行的 JavaScript。
7. **联机校验失败不写入。** Emby、WebDAV、AList、SMB 先连接校验，失败直接提示原因，不保存半成品。
8. **错误只提示、不写入。** 解析失败的链接返回 `ImportFailed`，界面只弹简短原因（例如「参数 url 只支持 http:// 或 https:// 地址」）。

当前导入行为没有破坏性操作：`vod` / `live` 相同地址是覆盖同名项，`conflux` 相同 id 是升级/覆盖，网盘位置每次新增一项。

## 4. 外部入口

- **系统打开链接**：`AndroidManifest.xml` 已声明 `mybox` scheme 的 `VIEW` intent（`BROWSABLE`），网页 / 笔记 / 聊天里的
  `mybox://import?...` 点开即进入 myBox。
- **从别的应用分享文字**：`ACTION_SEND` 的文本里如果包含 `mybox://...`，`ShareInbox` 直接按深链接处理（不再走「收到一个链接」的抓取预览）。
- **扫码**：扫码页把 `mybox://...` 二维码识别为深链接，交给同一个入口处理。
- **验证**：`ImportLinksTest` 覆盖解析、编码往返、脱敏、各类非法输入与 `DeepLinks` 接入；`QrScanTest` 覆盖扫码识别。

## 5. 与既有 `mybox://` 动作的关系

| 动作 | 用途 |
|---|---|
| `mybox://play?...` / `detail?...` | 播放 / 详情 |
| `mybox://search` / `live` / `history` / `settings` 等 | 页面跳转 |
| `mybox://import?...` | 导入来源（本协议） |

既有动作行为不变；旧版本 myBox 收到未知动作 `import` 会忽略，不会崩溃。

## 6. 参考实现

- `ImportLinks.parse(link)` → `ImportParseResult.Ok(ImportSource)` / `Error(message)`
- `ImportLinks.encode(source)` → 规范化链接（参数按 UTF-8 编码，空格写成 `%20`）
- `ImportLinks.defaultName(source)`、`displayAddress(source)`、`accountSummary(source)`、`warnings(source)`
- `ImportRunner.run(container, source)` → 执行导入并返回提示文字与跳转目标
