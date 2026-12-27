# 《余烬3》垂直切片 — Android 原生 Kotlin 工程

原生 Kotlin（自定义 View + Canvas 自绘游戏循环），**非 WebView、非混合**。
玩法数据全部在 JSON；核心逻辑在纯 Kotlin 模块 `core`（零 Android 依赖），可直接复用做 Windows/Linux(JVM) 桌面版。

## 0. 交付物
- **已构建好的 debug APK**：`build/Ember3-debug.apk`（本机 Kotlin 1.9.24 + aapt2 + d8 手工构建，apksigner v2/v3 签名）。
- **GitHub Actions 构建**：推仓库后在 Actions 下载 `Ember3-debug-apk` artifact（见 3.A）。
- **Gradle wrapper 已随包附带**（gradlew / gradlew.bat / gradle-wrapper.jar，Gradle 8.7），本地可直接 `./gradlew :app:assembleDebug`。
- 包名 `com.cyrene.ember3`，versionCode 1 / versionName 0.1.0，minSdk 26 / targetSdk 34（本地手工构建用 API 30 platform 链接，targetSdk 30）。

## 0.1 关于工作流文件的位置（重要）
本仓库的 GitHub 令牌没有 `workflow` 权限，无法直接推送 `.github/workflows/` 目录。因此工作流文件放在 **`ci/build-apk.yml`**。
启用云端构建二选一：
1. 在 GitHub 网页端把 `ci/build-apk.yml` 的内容新建为 `.github/workflows/build-apk.yml`（或直接上传该文件到该路径）；或
2. 换一个带 `workflow` 权限的令牌，把 `ci/build-apk.yml` 移到 `.github/workflows/build-apk.yml` 后推送。
之后 Actions 标签会出现 **build-apk**，运行完成在 Artifacts 下载 `Ember3-debug-apk`。

## 1. 环境要求
- **JDK 17**（AGP 8.5 强制；推荐 Temurin 17）
- **Android SDK**：cmdline-tools + platform-tools、`platforms;android-34`、`platforms;android-35`、`build-tools;34.0.0`
- **Gradle 8.7**（AGP 8.5.2 要求 ≥8.7；Kotlin 1.9.24）

## 2. 安装 SDK（命令行示例，Windows 同理）
```bash
mkdir -p ~/android-sdk/cmdline-tools
unzip commandlinetools-linux-11076708_latest.zip -d ~/android-sdk/cmdline-tools
mv ~/android-sdk/cmdline-tools/cmdline-tools ~/android-sdk/cmdline-tools/latest
export ANDROID_HOME=~/android-sdk
yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager \
  "platforms;android-34" "platforms;android-35" "build-tools;34.0.0" "platform-tools"
```
或用 Android Studio 的 SDK Manager 勾选 Android 14 (API 34)/15 (API 35) 与 Build-Tools 34.0.0。

## 3. 出 APK
### A. GitHub Actions（推荐，零本地环境）
1. 把 **Ember3 目录内容**（不是外层文件夹）作为独立新仓库推上去：
```bash
git init && git add . && git commit -m "Ember3 垂直切片"
git branch -M main
git remote add origin https://github.com/<你的用户名>/<新仓库名>.git
git push -u origin main
```
2. 构建触发：`.github/workflows/build-apk.yml` 在 **push 到任何分支**（推荐 `main`）时自动运行，也可在 Actions 页面手动 `Run workflow`。
3. **下载 APK**：仓库 → **Actions** 标签 → 选最新一次 **build-apk** 运行 → 页面下方 **Artifacts** 区块 → 下载 **`Ember3-debug-apk`** → 解压得到 `app-debug.apk`（直接可 adb install 安装；artifact 保留 30 天）。
4. 工作流要点：ubuntu-latest（Runner 自带 SDK 与已接受 license）+ `actions/setup-java@v4`(JDK 17) + `gradle/actions/setup-gradle@v4`(Gradle 8.7) → `gradle :app:assembleDebug` → 上传 `app/build/outputs/apk/debug/*.apk`。不依赖任何第三方 CDN 或外部脚本。

### B. Android Studio
打开工程根目录 → Sync（自动下载 Gradle 8.7/依赖/wrapper jar）→ `Build > Build App(s) APK(s)`。

### C. 命令行
```bash
cp local.properties.example local.properties   # 填入你的 sdk.dir（Studio 打开会自动生成）
./gradlew :app:assembleDebug                   # wrapper 已附带，Gradle 8.7
# 产物: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
### D. 本机无 Gradle 的手工构建（本仓库已用它产出 build/Ember3-debug.apk）
```bash
bash tools/build-local.sh
# 自动：下载 Kotlin 1.9.24 编译器 → kotlinc 编译 core+app → aapt2 编资源/清单
#      → d8 转 dex（含 kotlin-stdlib）→ 打包 assets → 对齐 → apksigner 签名
# 产物: build/Ember3-debug.apk
```

> 想用 compileSdk 35：安装 `platforms;android-35` 后，把 AGP 升到 8.6+ 并改 `app/build.gradle.kts` 的 compileSdk。

## 4. 工程结构
```
.github/workflows/build-apk.yml   CI：独立构建 APK 并上传 artifact（任何分支 push 触发）
core/src/main/kotlin/.../core/    纯 Kotlin 逻辑与数据层（零依赖，自带 Json.kt 解析器），无 Android 依赖
  Json.kt  Model.kt  Engine.kt  NightSim.kt
app/src/main/
  assets/data/*.json              玩法数值、关卡、波次 —— 改 JSON 即改游戏
  assets/bgm.wav                  循环 BGM（MediaPlayer 播放，切后台暂停）
  kotlin/.../GameView.kt          1280×720 虚拟舞台 Canvas 自绘 + 触摸命中
  kotlin/.../Screens.kt           六个画面绘制（标题/选人/调校/白天/夜晚/结算）
  kotlin/.../Ui.kt                配色、按钮、文字绘制工具
  kotlin/.../MainActivity.kt      沉浸全屏、安全区、返回键分级、SAF 导出/导入
  kotlin/.../BgmPlayer.kt         BGM 单实例播放与暂停/恢复
  kotlin/.../SaveSupport.kt       SharedPreferences 存档 + SAF 文件读写
  AndroidManifest.xml  res/       Manifest、主题、图标
tools/build-local.sh              本机无 Gradle 构建脚本
tools/fetch-kotlin.py             下载 Kotlin 编译器（Maven 镜像，断点续传）
tools/package_apk.py              打包对齐与校验
gradlew / gradlew.bat / gradle/wrapper/   Gradle 8.7 wrapper
```

## 5. 数据层（跨平台关键）
- 玩法数据：`app/src/main/assets/data/` 下 `characters/items/tunings/day/waves` 五个 JSON；`core` 只接收文本（自带极简 JSON 读写，无第三方库），桌面版从磁盘读同一批文件即可。
- 做 Windows/Linux 版：新增 `:desktop` 模块（Kotlin/JVM + Java2D 或 LWJGL），复用 `Engine`/`NightSim`（渲染无关，已用抽象坐标 100×60）+ 同一批 JSON。
- 存档：`SaveData`（JSON），结算屏导出、标题屏导入，走系统 SAF，无需存储权限，跨设备通用。

## 6. 玩法流程（垂直切片）
标题 → 选人（3 名幸存者各带技能）→ 调校台（废料买最多 2 项强化）→ 白天：暗道 4 房间搜刮 + 修电台（12 小时行动点）→ 夜晚：守 2 波感染者，第 2 波有特感【咆哮者】+ 军方干扰（电台已修复可呼叫空袭支援）→ 结算评分 → 存档导出/导入。

## 7. 校验情况与已知边界
- **已用 Kotlin 1.9.24 编译通过**（core+app，仅 core Json.kt 一处 unchecked-cast 警告），并产出 `build/Ember3-debug.apk`（apksigner v2/v3 验签通过）。
- 已做纯 JVM 逻辑测试：白天 → 夜晚 → 结算 → 存档/读档往返，127 条断言全过；坏存档/截断/恶意输入被拒绝。
- 图标为 PNG mipmap（沿用旧项目图标，主题风格略不符，可替换 `res/mipmap-*/ic_launcher.png`）；BGM 为生成的 2 秒循环 WAV；贴图/音效未做（纯形状渲染）。
- 数值平衡用默认参数做过扫描：正常点击补枪时三种打法均稳定可赢；不点击时也可能输（点击画面 = 80% 补枪，是关键操作）。调难度改 `tunings.json` / `day.json` / `waves.json` 即可。
- 未在真机/模拟器上实跑验证 Canvas 渲染、触摸、SAF 与 BGM（环境无设备），已编译+逻辑验证；建议装机后走一遍标题→选人→调校→白天→夜晚→结算→导出/导入、以及夜晚切后台再回来。
