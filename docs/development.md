# 开发说明

面向想自己构建、修改本工具的人。普通使用请看 [README](../readme.md)。

## 项目结构

| 目录 / 文件 | 内容 |
| --- | --- |
| `downloader.py`、`gallery_ui.py`、`gallery_art.py`、`gallery_motion.py`、`gallery_preferences.py`、`app.py` | Windows 版（Python + Tkinter，打包为单文件 EXE） |
| `android/` | 安卓版（Kotlin + Jetpack Compose） |
| `web/` | 网页版（原生 JavaScript 模块，无需构建，可安装为 PWA） |
| `tests/` | Windows 版单元测试 |
| `tools/` | 图标、字体生成脚本，以及抓包分析工具 |
| `assets/` | Windows 版图标、打包字体与首页插画 |

三个版本的接口请求、文件命名、卡背与跳过规则相同，修改时请同步：`downloader.py` ↔ `android/.../data`、`android/.../download` ↔ `web/js`。

首页的日间与夜间插画分别是 `assets/collection-stage.webp` 和 `assets/collection-night.webp`。替换插画时，请同步更新 `web/icons/` 下的同名文件和 `android/app/src/main/res/drawable-nodpi/` 下的 `collection_stage.webp`、`collection_night.webp`。网页和安卓可分别独立部署和构建。

主题、布局与艺人收藏独立保存在各端。Windows 使用 `%LOCALAPPDATA%\DiiCaDownloader\preferences.json`，安卓使用名为 `gallery` 的 SharedPreferences，网页使用带 `diica.` 前缀的 localStorage 键。收藏以来源和艺人 ID 区分，某个来源暂时不可用时仍保留相应的收藏。

## 数据来源

- DiiCa 使用 `https://diica.api.utoniq.com/graphql`，Liella! Collection 与 Liyuu Digital Collection 使用 `https://api.utoniq.com/graphql`，均为不需登录的公开 GraphQL 查询。
- DiiCa 请求必须带请求头 `x-utoniq-application-key: diica`（与官方 app 相同）；不带时服务器返回 2020–2022 年的旧数据。
- 艺人列表读取 `organization { topDisplayArtistIds }`，再分批查询 `artist(id:)`；每位艺人的卡包在打开时才用 `userCollections(artistId:)` 读取。
- 卡片原图是带签名的 `storage.googleapis.com` 链接，不允许网页跨域读取。网页版改为读取同一路径的 `https://ik.imagekit.io/utoniq/<路径>?tr=orig-true`，内容与原图逐字节相同；不加 `tr=orig-true` 会被转成 WebP。
- 卡片附带的视频和音频需要登录并持有卡片，本工具不获取。

## 文件命名规则

- 卡包文件夹：`艺人/[yyMMdd]卡包名称`，日期为本地时间的公开日期；名称中 Windows 不允许的字符替换为 `_`，最长 75 个字符。
- 卡片：以卡片名称命名，扩展名按实际图片格式；同一卡包中名称重复时，按卡包顺序加 ` (2)`、` (3)`。只下载选中卡片时也按整个卡包的顺序编号，保证名称一致。
- 卡背：保存在 `卡背` 文件夹，按小尺寸预览图的 MD5 分组，相同的卡背只保存一份，并记录在 `backs.json`（`{"version": 1, "backs": {MD5: 文件名}}`）。文件名为 `back-` 加上使用它的卡片的共同部分：人名加稀有度代码（`back-伊達さゆり UR`）；不同成员共用时只保留代码（`back-UR`）；卡片名没有代码时用卡片名；名称冲突时用单张卡片的编号或加序号。
- 旧版本（Windows 版）按 `卡包名称 [卡包 ID]`、`卡牌名称 [卡牌 ID]` 保存的文件夹和图片，以及放在卡包目录里的卡背，会在再次下载时改为新名称，不会重新下载。

## Windows 版

开发环境需要 Python 3.11 及以上、Tkinter，以及 Pillow：

```powershell
python -m pip install -r requirements.txt
python app.py                              # 运行
python -m unittest discover -s tests -v    # 测试
./build.ps1                                # 构建 dist/DiiCaDownloader.exe
```

构建脚本会安装锁定版本的 PyInstaller。应用图标为 `assets/app.ico`，可用 `python tools/make_icon.py 图标.png` 从带透明背景的方形 PNG 重新生成。

界面使用随 EXE 打包的 [Noto Sans CJK SC](https://github.com/notofonts/noto-cjk) 字体，按 [SIL Open Font License 1.1](../assets/OFL.txt) 授权，仅在程序运行时私有加载。Windows GDI 只能显示可变字体的默认细体，因此打包的常规体与粗体由 `tools/make_ui_fonts.py` 从可变字体裁出（需 `fonttools`）。

## 安卓版

工程位于 `android/`，需要 Android Studio 自带的 JDK 与 Android SDK：

```powershell
cd android
.\gradlew.bat test                 # JVM 单元测试
.\gradlew.bat connectedAndroidTest # 连接设备或模拟器时的设备测试
.\gradlew.bat assembleRelease      # 输出 app/build/outputs/apk/release/app-release.apk
```

正式版 APK 用 `android/keystore/release.jks` 签名，密码保存在 `android/keystore.properties`，两者都不提交到仓库，请另行备份：同一应用的更新必须用同一把密钥签名，丢失后用户只能卸载重装。缺少 `keystore.properties` 时 `assembleRelease` 会生成未签名的 APK。应用图标由 `python tools/make_android_icons.py 图标.png` 生成。

## 网页版

网站就是 `web/` 目录本身，不需要构建，也不依赖第三方库。本地预览需要 HTTP 服务器（Service Worker 与文件夹保存要求 `localhost` 或 HTTPS）：

```powershell
python -m http.server 8765 -d web   # 打开 http://localhost:8765/
```

- 测试：浏览器打开 `http://localhost:8765/tests/`，或运行 `node web/tests/run-node.mjs`。
- `web/tests/parity.html?artist=艺人ID&pack=卡包ID` 会真实下载一个卡包并列出每个文件的大小与 MD5，用于和 Windows 版的下载结果对比。
- 图标由 `python tools/make_web_icons.py` 从 `01-flat-chibi.png` 生成。
- 推送到 `main` 且 `web/` 有改动时，GitHub Actions（`.github/workflows/deploy-web.yml`）先运行测试，再发布到 GitHub Pages。仓库需在 Settings → Pages 把 Source 设为 “GitHub Actions”。

## 模拟抽卡

看图和抽卡从首页独立进入。网页保留原看图链接，抽卡路径以 `#/draw` 开头，卡包路径后加 `/album` 或 `/history` 可直达图鉴或记录。

每次抽取先在一个事务中保存整轮结果和卡池信息，成功后才揭晓。用来源与卡包 ID 隔离进度，按卡片 ID 统计副本。Windows 的 `draw_log.py` 用 SQLite 保存抽取顺序和当时的卡名、稀有度，`draw_archive.py` 负责图鉴和历史。网页的 `web/js/draw-book.js` 使用 IndexedDB，安卓的 `DrawStore.kt` 使用应用私有的 SQLite 数据库。验证时覆盖重启、离线查阅、跨包切换和存储失败，确保没有漏记或重复计数。

三端共用 `web/js/sound-design.js` 的合成器。网页用 Web Audio 按需在内存中生成声音，Windows 和安卓随安装包分发 `assets/sounds/` 中的九个 WAV。请用 Node.js 22.7 或更新版本执行以下命令。

- `node tools/generate_draw_sounds.mjs --demo` 重新生成九个音效和 `build/draw-sounds-demo.wav` 试听文件。
- `node tools/generate_draw_sounds.mjs --check` 只检查原生端音效与合成器输出是否一致。

UR 和限定卡的蓄力音从主重音前 410 毫秒开始。检查连续十连、跳过、关闭、静音和重启，确保同一轮只播放一次最高稀有度的完整音效，首次访问、刷新和离线缓存均不发起音频文件请求。

三端都用完整卡包按卡片 ID 去重后建池。抽卡前按现有档位计算概率，抽取时先选档、再选卡。修改权重或稀有度映射时，同步检查 Windows 的 `draw_pool.py`、网页的 `web/js/draw.js` 和 `web/js/catalog.js`、安卓的 `DrawPool.kt` 和 `DetailScreen.kt`。公开图鉴只提供卡片稀有度，模拟权重由本项目定义。

Windows 用 `draw_window.py` 和 `draw_stage.py` 展示抽卡，`draw_art.py` 绘制卡背和舞台。网页的 `web/js/views/draw.js` 与安卓的 `DrawScreen.kt`、`DrawCard.kt` 使用预先导出的 WebP 卡背。动效开始前先确定整轮结果。测试时用超过一页的卡包，检查筛选后卡池完整、重复卡只在首次出现处标 NEW、跳过动效不重复计数、预览保留十连顺序。

## 动效验证

三端的动画都只处理显示层。Windows 的 `gallery_motion.py` 用 Tk 定时器和 Pillow，网页的 `web/js/motion.js` 使用 Web Animations API，安卓的 `CardMotion.kt` 和 `PreviewMotion.kt` 使用 Compose。

修改动效时，分别在开启和关闭系统动画的情况下检查卡包入场、勾选、翻面、旋转和切卡。也要在网络较慢时连续切换卡片、翻面中途缩放或退出，确认迟到的图片不会替换当前卡面，原图加载完成后不会重复播放进场动画。

## 发布新版本

发布前同步修改 `assets/windows-version.txt` 和 `android/app/build.gradle.kts` 中的版本号，并递增 Android 的 `versionCode`。使用纯数字版本标签（例如 `1.1.0`）时，将本地构建的 EXE 和签名 APK 一起上传到对应的 GitHub Release。使用带 `v` 前缀的标签时，也可以让工作流构建 Windows 版。

1. 推送 `v*` 标签（例如 `v2.0.0`）：GitHub Actions（`build-windows.yml`）运行测试、构建 EXE，并创建同名 Release 附上 `DiiCaDownloader.exe`。
2. APK 需要本地的签名密钥，请在本地运行 `assembleRelease`，把 APK 改名为 `DiiCaDownloader.apk` 后上传到同一个 Release。
3. 网页版随 `main` 自动发布，不需要单独操作。

## 旧版抓包脚本

`step1.bat`、`step2.bat`、`save_responses.py` 和 `save_pictures.py` 是最初的抓包方式（手机经电脑上的 mitmproxy 代理，打开官方 app 浏览卡包，再从保存的响应中下载图片），仍保留给已经保存了 `responses` 文件的用户；没装 Python 的话，第二步可以直接运行 `save_pictures.exe`。新版本与这些脚本、抓包文件互不依赖。

`capture.bat` 与 `tools/capture_api.py`、`tools/replay_capture.py` 用于分析官方 app 的请求。抓包文件可能包含登录令牌，已在 `.gitignore` 中排除，请勿提交。
