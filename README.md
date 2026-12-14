# NCM 连点收藏（ncmlike）

网易云音乐「暂停/播放」连点收藏小工具。用通知使用权被动读取播放状态，不注入、不 hook、不需要 root。

## 触发规则（v1.1）

**3 秒内按 2 次「暂停/播放」**

- 当前歌曲**没收藏** → 收藏到「我喜欢的音乐」
- 当前歌曲**已收藏** → 不做任何改动（不会把红心取消掉）

连按 2 次等于状态来回翻转 2 次，净状态不变，所以音乐不会真的停在暂停上。

## 目录结构

```
ncmlike/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/pwh/ncmlike/
│       │   ├── MainActivity.java      界面
│       │   ├── WatcherService.java    常驻监听，判定「3 秒 2 次」
│       │   ├── Core.java              配置 + 收藏流程（查已收藏 → 未收藏才写）
│       │   ├── NeteaseApi.java        网易云旧版 /api/ 客户端（搜索/详情/查红心/收藏）
│       │   └── NlsService.java        空的通知监听服务，只为拿权限
│       └── res/drawable/ic_launcher.xml
├── build.gradle
├── settings.gradle
├── gradle.properties
└── .github/workflows/build-apk.yml     GitHub 云端编译
```

## 关键实现

- `WatcherService`：只统计 `PLAYING <-> PAUSED` 的翻转；3 秒窗口内攒够 2 次就触发，触发后 5 秒冷却防重复。
- `Core.doLike()`：取当前歌曲 → 解析 trackId（优先用播放器上报的 `METADATA_KEY_MEDIA_ID`，失败再按「歌名 歌手」搜索）→ **先查是否已收藏** → 已收藏直接返回 → 未收藏才发 `like=true`。
- `NeteaseApi.isLiked()`：三层兜底（`/api/song/like/get` POST → 同名 GET → `/api/playlist/detail?id=uid` 看我喜欢的音乐歌单），外加本地已收藏 id 缓存。
- `like=true` 本身是幂等写操作，即使判断失败也不会把红心取消。

## 在 GitHub 上发布（网页版，不用装任何工具）

1. 注册/登录 GitHub，右上角 `+` → **New repository**。
2. Repository name 填 `ncmlike`，选 **Private**（自己用）或 Public，**不要**勾选 Add README / .gitignore / license，点 **Create repository**。
3. 进仓库后点 **uploading an existing file**（或 `Add file` → `Upload files`）。
4. 把 `ncmlike` 文件夹里的**内容**（不是文件夹本身）拖进去：`app`、`.github`、`build.gradle`、`settings.gradle`、`gradle.properties`、`.gitignore`、`README.md`。
   - 注意 `.github` 是隐藏文件夹，Windows 资源管理器要先开「显示隐藏项目」才能看到。
   - 拖拽上传支持整个文件夹，浏览器会保留目录结构。
5. 下面填 commit message（随便写，如 `init`），点 **Commit changes**。

> 如果嫌网页上传麻烦，也可以在装了 Git 的电脑上：
>
> ```bash
> cd ncmlike
> git init
> git add .
> git commit -m "init"
> git branch -M main
> git remote add origin https://github.com/<你的用户名>/ncmlike.git
> git push -u origin main
> ```

## 在 GitHub 上编译（Actions 自动出 APK）

仓库里已经有 `.github/workflows/build-apk.yml`，推上去就会自动跑：

1. 仓库顶部点 **Actions**。
2. 左侧选 **Build APK**，会看到一条正在跑（黄点）的记录，等它变绿勾（首次约 3–5 分钟，要下 Gradle 和 AGP）。
3. 点进那次运行，页面底部 **Artifacts** → 下载 `ncmlike-debug-apk.zip`。
4. 解压得到 `app-debug.apk`，传到手机安装。

也可以手动触发：**Actions** → **Build APK** → 右侧 **Run workflow** → **Run workflow**。

编译日志出错时，看红色步骤里的报错行；`--stacktrace` 已经开着。

## 装到手机后必须开的权限

APK 是 debug 签名的，属于「未知来源」，装的时候系统会拦一下，允许即可。装完**不要直接点启动**，按下面开权限：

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
2. 粘到 App 的 Cookie 输入框 → **保存配置**。
3. 点 **启动监听**，通知栏出现「NCM 连点收藏 / 待命中：3 秒内按 2 次暂停/播放」。
4. 手机放歌，想收藏时快速按两下暂停/播放（间隔小于 3 秒）。
5. 打开 App 看日志：会出现 `已加入「我喜欢的音乐」: 歌名 - 歌手`，或者 `已收藏，不改动: 歌名`。

## 常见问题

| 现象 | 原因 / 处理 |
| --- | --- |
| 日志「缺少通知使用权」 | 权限没开，点「通知使用权」按钮去开 |
| 日志「没找到网易云音乐会话」 | 网易云没在播放，或通知栏没有网易云的播放控件 |
| 搜不到歌 / 收藏错版本 | 网易云改了上报的 `MEDIA_ID`，把「优先使用播放器上报的歌曲 ID」关掉试试 |
| Cookie 失效（code=301/-462） | 重新从浏览器复制 Cookie；换设备登录后旧 Cookie 会失效 |
| 按两下没反应 | 检查日志有没有「检测到 3 秒内按 2 次」；没有则是播放状态没上报（部分机型锁屏时不更新） |
| 收藏成功了但红心没亮 | 网易云客户端缓存，杀进程重开即可 |

## 已知限制

- 只监听网易云（包名含 `cloudmusic` / `netease`）。
- 判断「已收藏」依赖旧版 `/api/` 接口，接口一旦下线会退化为「无法确认 → 按未收藏处理」，但因为 `like=true` 幂等，不会误取消收藏。
- 3 秒内「暂停→播放」也会被判成一次连点，这是规则本身的代价；如果嫌误触发，可以把 `Core.WINDOW_MS` 改小到 1500。
