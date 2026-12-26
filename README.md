# 《余烬3》垂直切片 — Android 原生 Kotlin 工程

原生 Kotlin（自定义 View + Canvas 自绘游戏循环），**非 WebView、非混合**。
玩法数据全部在 JSON；核心逻辑在纯 Kotlin 模块 `core`（零 Android 依赖），可直接复用做 Windows/Linux(JVM) 桌面版。

## 0. 为什么本包没有 APK / wrapper jar
生成环境为离线沙箱（无 JDK/SDK，无网络出口），无法产出二进制。因此：
- **APK** 由 GitHub Actions 云端构建（见 3.A），或本地按 3.B/3.C 构建；
- **`gradle/wrapper/gradle-wrapper.jar`** 是二进制，无法随源码包附带。`gradlew` 脚本已就位，jar 会在 CI 构建时自动生成（`gradle wrapper`），本地也可用 Gradle 8.7 或 Android Studio 补齐。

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
1. 解压本包，把 **Ember3 目录内容**（不是外层文件夹）作为独立新仓库推上去：
```bash
unzip Ember3-source.zip && cd Ember3
git init && git add . && git commit -m "Ember3 垂直切片"
git branch -M main
git remote add origin https://github.com/<你的用户名>/<新仓库名>.git
git push -u origin main
```
2. 构建触发：`.github/workflows/build-apk.yml` 在 **push 到任何分支**（推荐 `main`）时自动运行，也可在 Actions 页面手动 `Run workflow`。
3. **下载 APK**：仓库 → **Actions** 标签 → 选最新一次 **build-apk** 运行 → 页面下方 **Artifacts** 区块 → 下载 **`Ember3-debug-apk`** → 解压得到 `app-debug.apk`（直接可 adb install 安装；artifact 保留 90 天）。
4. 工作流要点：ubuntu-latest（Runner 自带 SDK 与已接受 license）+ `actions/setup-java@v4`(JDK 17) + `gradle/actions/setup-gradle@v4`(Gradle 8.7) → `gradle wrapper` 补齐 jar → `./gradlew assembleDebug` → 上传 `app/build/outputs/apk/debug/*.apk`。不依赖任何第三方 CDN 或外部脚本。

### B. Android Studio
打开工程根目录 → Sync（自动下载 Gradle 8.7/依赖/wrapper jar）→ `Build > Build App(s) APK(s)`。

### C. 命令行
```bash
cp local.properties.example local.properties   # 填入你的 sdk.dir（Studio 打开会自动生成）
gradle wrapper --gradle-version 8.7            # 生成 gradle-wrapper.jar 后 ./gradlew 即可用
./gradlew assembleDebug
# 产物: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> 想用 compileSdk 35：安装 `platforms;android-35` 后，把 AGP 升到 8.6+ 并改 `app/build.gradle.kts` 的 compileSdk。

## 4. 工程结构
```
.github/workflows/build-apk.yml   CI：独立构建 APK 并上传 artifact（任何分支 push 触发）
core/                             纯 Kotlin 逻辑与数据层（Gson），无 Android 依赖
  Model.kt  Json.kt  Engine.kt  NightSim.kt
app/                              Android 壳（Choreographer 循环 + Canvas 自绘）
  assets/data/*.json              玩法数值、关卡、波次 —— 改 JSON 即改游戏
  GameView.kt  GameKit.kt  ScreensMenu/Tuning/Day/Night/Result.kt
  MainActivity.kt  SaveIO.kt     入口 + SAF 存档导入导出
gradlew / gradlew.bat             Wrapper 脚本（jar 由 CI/Studio/gradle wrapper 生成）
```

## 5. 数据层（跨平台关键）
- 玩法数据：`app/src/main/assets/data/` 下 `characters/items/tunings/day/waves` 五个 JSON；`core` 只接收文本，桌面版从磁盘读同一批文件即可。
- 做 Windows/Linux 版：新增 `:desktop` 模块（Kotlin/JVM + Java2D 或 LWJGL），复用 `Engine`/`NightSim`（渲染无关，已用抽象坐标 100×60）+ 同一批 JSON。
- 存档：`SaveData`（JSON），结算屏导出、标题屏导入，走系统 SAF，无需存储权限，跨设备通用。

## 6. 玩法流程（垂直切片）
标题 → 选人（3 名幸存者各带技能）→ 调校台（废料买最多 2 项强化）→ 白天：暗道 4 房间搜刮 + 修电台（12 小时行动点）→ 夜晚：守 2 波感染者，第 2 波有特感【咆哮者】+ 军方干扰（电台已修复可呼叫空袭支援）→ 结算评分 → 存档导出/导入。

## 7. 校验情况与已知边界
- 已做离线深度静态检查：import 可解析、包名与目录一致、无 R 引用、无 AndroidX/Compose 混入、AGP/Gradle/Kotlin 版本匹配、Manifest/图标/包名/版本齐备（工具与输出见交付说明）。
- **Kotlin 代码未经编译器验证**（沙箱无 JDK）；若 CI 构建报错，多为小语法问题，按报错行修正即可，数据/逻辑层已通过同等规则模拟验证。
- 图标为 vector（Android 8.0 之前部分启动器可能不显示）；贴图/音效未做（纯形状渲染）。
- 数值平衡按“12 小时 / 2 波”调校：不调校约 58% 修好电台、带调校约 91%；调难度改 `day.json`、`waves.json` 即可。
