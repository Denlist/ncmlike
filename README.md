# NCM 连点收藏（ncmlike）

网易云音乐「暂停/播放」连点收藏小工具。用通知使用权被动读取播放状态，不注入、不 hook、不需要 root。

## 触发规则（v1.2）

**在设定窗口内按 2 次「暂停/播放」**，窗口默认 3 秒，App 里可调 1–10 秒。

- 当前歌曲**没收藏** → 收藏到「我喜欢的音乐」
- 当前歌曲**已收藏** → 不做任何改动（不会把红心取消掉）

连按 2 次等于状态来回翻转 2 次，净状态不变，所以音乐不会真的停在暂停上。

## 目录结构

```
ncmlike/
├── app/
│   ├── build.gradle                   固定签名配置 + versionCode 3 / 1.2
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/pwh/ncmlike/
│       │   ├── MainActivity.java      界面（窗口秒数 / Cookie / 日志）
│       │   ├── WatcherService.java    常驻监听，判定「窗口内 2 次」
│       │   ├── Core.java              配置 + 收藏流程（查已收藏 → 未收藏才写）
│       │   ├── NeteaseApi.java        网易云旧版 /api/ 客户端（搜索/详情/查红心/收藏）
│       │   └── NlsService.java        空的通知监听服务，只为拿权限
│       └── res/drawable/ic_launcher.xml
├── build.gradle
├── settings.gradle
├── gradle.properties
├── keystore.jks                       固定签名密钥（不进仓库，见下）
└── .github/workflows/build-apk.yml    GitHub 云端编译 + 自动发 Release
```

## 关键实现

- `WatcherService`：只统计 `PLAYING <-> PAUSED` 的翻转；在 `Core.windowMs()` 窗口内攒够 2 次就触发，触发后 5 秒冷却防重复。窗口每次触发时实时读配置，改完保存会重启一次监听。
- `Core.doLike()`：取当前歌曲 → 解析 trackId（优先用播放器上报的 `METADATA_KEY_MEDIA_ID`，失败再按「歌名 歌手」搜索）→ **先查是否已收藏** → 已收藏直接返回 → 未收藏才发 `like=true`。
- `NeteaseApi.isLiked()`：三层兜底（`/api/song/like/get` POST → 同名 GET → `/api/playlist/detail?id=uid` 看我喜欢的音乐歌单），外加本地已收藏 id 缓存。
- `like=true` 本身是幂等写操作，即使判断失败也不会把红心取消。

## 固定签名（重要）

debug 签名的包每次构建密钥都不同，覆盖安装会报「签名冲突」，只能卸载重装（Cookie 白丢）。
所以这里用一份固定的 `keystore.jks` 签 release 包：

| 项 | 值 |
| --- | --- |
| 文件 | `keystore.jks`（已在 `.gitignore` 里，不进仓库） |
| alias | `ncmlike` |
| storePassword / keyPassword | `ncmlike2026` |
| 有效期 | 10000 天 |
| 证书 SHA-256 | `C9:50:D6:65:D4:21:C3:BA:F1:17:80:C5:C9:BF:35:C4:F3:ED:BE:2E:01:91:CB:4C:44:5F:E7:07:6D:59:C1:2D` |

`app/build.gradle` 逻辑：根目录有 `keystore.jks` 就用它签 release，没有就退回 debug 签名（并会在 CI 日志里 warning）。

**密钥要备份好**：丢了就再也发不出能覆盖安装的更新，只能让用户卸载重装。

CI 上的密钥放在仓库 Secret：`KEYSTORE_BASE64`（`keystore.jks` 的 base64 单行文本）。

## 用 Windows 终端上传到 GitHub

仓库已存在：<https://github.com/Denlist/ncmlike>

```powershell
# 0. 只需第一次：设置提交身份
git config --global user.name "Denlist"
git config --global user.email "denlist@users.noreply.github.com"

# 1. 克隆现有仓库到旁边
cd C:\Users\Weihong\WorkBuddy\2026-12-14-19-09-49
git clone https://github.com/Denlist/ncmlike.git ncmlike-push

# 2. 把本地工程覆盖过去（排除构建产物和密钥）
robocopy ncmlike ncmlike-push /E /XD .gradle build .git /XF local.properties keystore.jks keystore-base64.txt

# 3. 提交并推送
cd ncmlike-push
git add -A
git commit -m "v1.2: 触发窗口可调 + 固定签名（keystore）"
git push
```

`git push` 时会弹窗让你登录 GitHub（Git Credential Manager），登录一次以后就不用再输。
如果没弹窗而是问用户名密码：用户名填 `Denlist`，密码填 **Personal Access Token**（GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens，给 `Contents: Read and write` 权限），不要填登录密码。

## GitHub 上编译 + 自动发 Release

1. 仓库 **Settings → Secrets and variables → Actions → New repository secret**，Name 填 `KEYSTORE_BASE64`，Value 粘贴 `keystore-base64.txt` 的全部内容（一行，约 3.6KB）。
2. **Actions → Build APK → Run workflow**，`version` 填 `v1.2` → Run。
3. 跑完在 **Releases** 里就有 `v1.2`，附件 `ncmlike-v1.2.apk`；Artifacts 里也有 `ncmlike-release-apk.zip`。
4. 日志里 `Verify signature` 那步会打印证书 SHA-256，应该和上表完全一致——这是「签名没变」的凭证。

不填 version 直接跑 = 只编译不发 Release。也可推 tag 触发：`git tag v1.3 && git push origin v1.3`。

## 装到手机后必须开的权限

APK 是自签名、非应用商店来源，属于「未知来源」，装的时候系统会拦一下，允许即可。装完**不要直接点启动**，按下面开权限：

### 1. 通知使用权（必需，否则读不到播放状态）

- 打开 App，点 **通知使用权** 按钮 → 跳到系统「通知使用权/通知访问」列表 → 找到 **NCM连点收藏** → 打开。
- 部分 ROM 路径不同：
  - 小米/Redmi（HyperOS、MIUI）：设置 → 应用设置 → 应用管理 → 特殊权限 → 通知使用权
  - 华为/荣耀：设置 → 应用 → 权限管理 → 右上角 ⋮ → 特殊访问权限 → 通知使用权
  - OPPO/一加/realme：设置 → 应用管理 → 特殊应用权限 → 通知使用权
  - vivo/iQOO：设置 → 应用与权限 → 权限管理 → 通知使用权
  - 三星：设置 → 通知 → 高级设置 → 通知使用权
- 打开后回到 App，状态栏应显示 **通知使用权: 已授予**。

### 2. 电池 / 后台（必需，否则进程被杀就不触发）

- 点 **电池白名单** 按钮 → 选「允许」。
- 另外建议手动再做两件事（各家名字不同）：
  - 应用信息 → 耗电管理/电池 → 选 **无限制 / 允许后台活动**
  - 应用信息 → 自启动 / 关联启动 → **允许**（小米、华为、OPPO、vivo 必做）
  - 最近任务列表里把本 App **锁定/加锁**，别一键清理掉

### 3. 通知权限（Android 13+）

首次打开会弹通知权限，必须允许——常驻通知是前台服务的"身份证"，拒绝会导致服务被系统判定异常。

## 使用

1. 电脑浏览器登录 <https://music.163.com>，F12 → Application/存储 → Cookies → `https://music.163.com`，复制 `MUSIC_U` 的值（有时还要 `__csrf`），拼成：
   ```
   MUSIC_U=xxxxx; __csrf=yyyyy
   ```
2. 粘到 App 的 Cookie 输入框。
3. 「触发窗口」填秒数（默认 3，可 1–10）→ **保存配置**。
4. 点 **启动监听**，通知栏出现「NCM 连点收藏 / 待命中：3 秒内按 2 次暂停/播放」。
5. 手机放歌，想收藏时在窗口时间内快速按两下暂停/播放。
6. 打开 App 看日志：会出现 `已加入「我喜欢的音乐」: 歌名 - 歌手`，或者 `已收藏，不改动: 歌名`。

## 常见问题

| 现象 | 原因 / 处理 |
| --- | --- |
| 日志「缺少通知使用权」 | 权限没开，点「通知使用权」按钮去开 |
| 日志「没找到网易云音乐会话」 | 网易云没在播放，或通知栏没有网易云的播放控件 |
| 搜不到歌 / 收藏错版本 | 网易云改了上报的 `MEDIA_ID`，把「优先使用播放器上报的歌曲 ID」关掉试试 |
| Cookie 失效（code=301/-462） | 重新从浏览器复制 Cookie；换设备登录后旧 Cookie 会失效 |
| 按两下没反应 | 看日志有没有「检测到 N 秒内按 2 次」；没有则是播放状态没上报（部分机型锁屏时不更新） |
| 容易误触发 | 把触发窗口调小到 1–2 秒；「暂停→播放」间隔太短也会算一次连点 |
| 收藏成功了但红心没亮 | 网易云客户端缓存，杀进程重开即可 |
| 装新版本提示「应用未安装/签名冲突」 | 之前装的是别的签名（比如早期 debug 包），先卸载再装；换到本项目的固定 keystore 之后就不会再冲突 |

## 已知限制

- 只监听网易云（包名含 `cloudmusic` / `netease`）。
- 判断「已收藏」依赖旧版 `/api/` 接口，接口一旦下线会退化为「无法确认 → 按未收藏处理」，但因为 `like=true` 幂等，不会误取消收藏。
- 窗口内「暂停→播放」也会被判成一次连点，这是规则本身的代价；嫌误触发就把窗口调小。
