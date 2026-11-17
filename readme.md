# DiiCa 图鉴下载器

下载 DiiCa、Liella! Collection、Liyuu Digital Collection **公开图鉴中的预览图**。Windows 用户只需运行 `DiiCaDownloader.exe`，无需安装 Python、mitmproxy、代理证书，也无需手机。

## 使用方法

1. 从本仓库的 [Releases](https://github.com/silverbullet522/Save-DiiCa-Images-Automatically/releases) 下载 `DiiCaDownloader.exe` 并双击运行。
2. 在艺人页面选择艺人；DiiCa 艺人与官方 app 首页列出的一致，ペイトン尚未、LIELLA、LIYUU 排在前面。启动时只读取艺人列表，进入某位艺人后才读取其卡包并显示卡包数量；再次进入不会重新读取，刷新列表后重新读取。进入卡包页面后，封面与卡包信息按公开日期从新到旧排列。可勾选卡包下载，或下载该艺人的全部卡包。
3. 点击卡包进入详情，查看封面、介绍与卡片。卡片上标有稀有度，带视频或音频的卡片另有标记，可按类型和稀有度筛选。滚动时会继续加载卡片；点击卡片可打开可调整大小的预览窗口，用按钮或左右方向键切换前后卡片，用「查看背面」或上下方向键翻看卡背。预览显示原图，可用鼠标滚轮、底部的缩放按钮与滑块、百分比菜单或 `+`/`-`/`0` 键缩放，放大后拖动图片查看局部，双击在适应窗口与 100% 之间切换。可只下载勾选的卡片，或下载本卡包全部内容。
4. 底部可更改保存目录，默认是 Windows“图片”文件夹下的 `DiiCa Images`；下载进度与取消按钮也在底部。

下载整个卡包会保存封面、卡牌正面、卡背及 `description.txt`；只下载选中卡片时仅保存这些卡片的正面和卡背。卡背保存在卡包目录下的 `卡背` 文件夹中，同一卡包中相同的卡背只保存一份，按使用它的卡片名中不同的部分命名：人名加稀有度代码，如 `back-伊達さゆり UR`、`back-ペイトン尚未 N`；卡片名不含人名时为 `back-UR`；几位成员共用同一卡背时只保留稀有度代码；卡片名没有稀有度代码时使用卡片名；已保存的卡背记录在同一文件夹的 `backs.json` 中。旧版本保存在卡包目录里的卡背，会在再次下载该卡包时移入 `卡背` 文件夹并按新规则改名，不会重新下载。图片按 `艺人/[公开日期]卡包名称/卡牌名称` 保存，如 `ペイトン尚未/[250101]ペイトン尚未バースデーパーティー2024「ミラクル」Pack/N006.jpg`，扩展名与实际图片格式一致；同一卡包里卡牌名称重复时，后出现的加 ` (2)`、` (3)`。旧版本按 `卡包名称 [卡包 ID]`、`卡牌名称 [卡牌 ID]` 保存的文件夹和图片，会在再次下载时改为新名称，不会重新下载。同一目录再次下载会跳过已完成文件，取消后可继续。若接口、网络或某张图片出错，窗口会显示原因。程序只使用公开接口，不读取账号私有内容。卡片附带的视频和音频只提供给已登录的持卡账号并受保护，本程序不获取。

## 安卓版

安装 `DiiCaDownloader.apk`（需 Android 8.0 及以上）。功能与电脑版相同：艺人、卡包、卡片三级浏览，类型与稀有度筛选，预览中左右滑动切换、双指或按钮缩放、翻看卡背，下载整个卡包或所选卡片。

- 第一次下载时会弹出系统文件夹选择器，选择保存位置（例如「图片」），程序在其中建立 `DiiCa Images`，目录结构、文件名、卡背和跳过规则与电脑版一致；之后可在右上角菜单 →「保存位置」更改。
- 下载在后台进行，通知栏显示进度并可取消；Android 13 及以上会询问是否允许通知。
- 艺人页下拉即可刷新列表；界面跟随系统深色模式。

## 网页版

在浏览器中打开 <https://silverbullet522.github.io/Save-DiiCa-Images-Automatically/>，电脑和手机都能用，无需安装。功能与电脑版、安卓版相同；网页直接读取公开接口，不经过任何服务器或代理。

- 可以安装为应用：Chrome / Edge 点地址栏或右上角的「安装应用」按钮；iPhone / iPad 在 Safari 中点「分享」→「添加到主屏幕」；安卓 Chrome 在菜单中选「添加到主屏幕」/「安装应用」。安装后从桌面图标打开，没有网络时界面也能打开。
- 保存位置：电脑上的 Chrome / Edge 可选择一个文件夹，图片按电脑版的目录结构、文件名与卡背规则保存，再次下载会跳过已有文件（可直接选择电脑版用过的文件夹）。其他浏览器（手机浏览器、Safari、Firefox）每个卡包下载为一个 ZIP 文件，解压后为同样的 `艺人/[公开日期]卡包名称/…` 目录。右上角文件夹按钮可切换保存方式。
- 页面地址包含当前艺人、卡包和卡片，可以收藏或分享，刷新后停留在原处。
- 原图经 ImageKit 的原样输出（`?tr=orig-true`）读取，与电脑版下载的文件逐字节一致。

## 开发与构建

### 网页版

网站就是 `web/` 目录本身：原生 JavaScript 模块，不需要构建，也不依赖第三方库。本地预览需用 HTTP 服务器（Service Worker 与文件夹保存要求 `localhost` 或 HTTPS）：

```powershell
python -m http.server 8765 -d web   # 打开 http://localhost:8765/
```

测试在浏览器中打开 `http://localhost:8765/tests/`，或用 Node.js 运行 `node web/tests/run-node.mjs`。图标由 `python tools/make_web_icons.py` 从 `01-flat-chibi.png` 生成。推送到 `main` 且 `web/` 有改动时，GitHub Actions（`deploy-web.yml`）会先运行测试，再发布到 GitHub Pages；需在仓库 Settings → Pages 把 Source 设为 “GitHub Actions”。

### 安卓

工程位于 `android/`（Kotlin + Jetpack Compose）。需要 Android Studio 自带的 JDK 与 Android SDK：

```powershell
cd android
.\gradlew.bat test                 # JVM 单元测试
.\gradlew.bat connectedAndroidTest # 连接设备或模拟器时的设备测试
.\gradlew.bat assembleRelease      # 输出 app/build/outputs/apk/release/app-release.apk
```

正式版 APK 用 `android/keystore/release.jks` 签名，密码保存在 `android/keystore.properties`，两者都不提交到仓库，请另行备份：同一应用的更新必须用同一把密钥签名，丢失后只能卸载重装。缺少 `keystore.properties` 时 `assembleRelease` 会生成未签名的 APK。应用图标由 `python tools/make_android_icons.py 图标.png` 生成。

### 电脑版

开发环境需要 Python 3.13、Tkinter，以及用于封面预览的 Pillow：

```powershell
python -m pip install -r requirements.txt
python app.py
python -m unittest discover -s tests -v
./build.ps1
```

构建脚本会安装锁定版本的 PyInstaller，输出 `dist/DiiCaDownloader.exe`。应用图标为 `assets/app.ico`，可用 `python tools/make_icon.py 图标.png` 从带透明背景的方形 PNG 重新生成。最终用户不需要这些开发工具。推送 `v*` 标签时，GitHub Actions 会运行测试、构建 Windows EXE，并将其附加到该标签的 GitHub Release；也可以手动触发工作流下载构建产物。

界面使用随 EXE 打包的 [Noto Sans CJK SC](https://github.com/notofonts/noto-cjk) 字体，无需安装字体。字体按 [SIL Open Font License 1.1](assets/OFL.txt) 授权，仅在程序运行时私有加载。Windows 高 DPI 显示器上会按实际像素绘制界面。Windows GDI 只能显示可变字体的默认细体，因此打包的常规体与粗体由 `tools/make_ui_fonts.py` 从 Noto Sans CJK SC 可变字体裁出（需 `fonttools`，仅开发时使用）。

## 旧版脚本

`step1.bat`、`step2.bat`、`save_responses.py` 和 `save_pictures.py` 仍保留，供已经保存了 `responses` 文件的用户使用；没装 Python 的话，第二步可以直接运行 `save_pictures.exe`。新版 EXE 与这些脚本、抓包文件互不依赖。请勿将 mitmproxy 抓包文件或登录令牌提交到仓库。
