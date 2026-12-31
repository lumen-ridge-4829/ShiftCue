# 到点打 · ShiftCue

[![Privacy](https://img.shields.io/badge/Location%20Data-100%25%20Local-brightgreen)](#隐私与安全承诺)
[![Platform](https://img.shields.io/badge/Android-12%2B%20(API%2031--36)-3DDC84)](#技术栈)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

**到点打（ShiftCue）** 是一款**位置纯本地、最小网络边界、完全可配置**的开源 Android 通勤与工时提醒工具。  
在用户设定的工作日与时间窗内，检测到达目标地点围栏后发出提醒并支持一键打开用户自选的目标应用；在记录当日到岗起点后，按用户设定的工时与最早下班时刻自动倒计时提醒下班。

> **合规声明**：本应用仅提供本地地理围栏与定时提醒以及用户主动点击后的应用唤起，**不提供**自动代打卡、无障碍自动点击、模拟定位或任何数据上传功能。

---

## 核心特性

- **位置与配置 100% 本机不上传**：所有地点坐标、规则配置与诊断日志仅保存在本机，关闭系统云备份（`allowBackup=false`），不接入第三方定位/地图/分析 SDK；`INTERNET` 权限**仅用于**只读检查 GitHub Releases 更新与在线刷新公开法定节假日 JSON 数据。
- **全参数可自定义**：
  - **地点围栏**：自定义名称、经纬度（支持一键获取当前位置 / 手动输入 / 粘贴坐标解析）、触发半径（50–1000m）、定位精度阈值与保守进圈模式。
  - **多地区法定工作日历（支持在线独立更新）**：内置 **中国大陆（2026–2027 含调休）** 与 **日本（2026–2027 国民の祝日/振替休日/国民の休日）**，支持在线一键刷新远端 `calendars/*.json`（与 App 发版解耦）及 SAF 本地导入，日常判定 100% 离线。
  - **上班监听窗**：仅在设定时间窗内由精确闹钟拉起前台定位服务，触发一次或到达截止时间立即停服省电；拒绝订阅前缓存、超 60 秒旧点与模拟定位。
  - **目标应用自选**：合规列举本机桌面可启动应用供自选（无需 `QUERY_ALL_PACKAGES`），或设为「仅提醒不打开应用」。
  - **下班倒计时**：支持自定义最低工时与最早下班时刻（`max(起点 + 工时, 最早下班时刻)`），默认以首次点击当日上班通知为起点（重复点击不顺延），同时支持主页手动记录/修正今日到岗时间。
- **高可靠状态机**：防重复优先去重、重启/改时间/改时区/升级自动恢复闹钟、诊断与测试通知严格隔离不污染正式计时。
- **配置便携**：通过系统文件选择器（SAF）导出/导入本机 JSON 规则配置。
- **应用内检查与下载更新**：支持手动检查 GitHub Releases 新版本与更新日志，应用内下载 APK（带进度与可选 SHA-256 校验）并拉起系统安装器直接更新。

---

## 技术栈

- **语言与 UI**：Kotlin + Jetpack Compose（Material Design 3）
- **构建系统**：标准 Android Gradle（Min SDK 31 / Target SDK 36）
- **本地存储**：Jetpack DataStore（Preferences）
- **研发与文档**：
  - 产品需求与验收标准：[docs/prd/v1.0.md](docs/prd/v1.0.md)
  - 协作规范：所有需求、缺陷与代码变更均通过 GitHub Issues 与 Pull Requests 跟踪与审查。

---

## 隐私与安全承诺

1. **最小网络边界**：`INTERNET` 仅用于只读查询 GitHub Releases 与公开法定节假日 JSON，绝不上传任何位置、规则或设备信息（`usesCleartextTraffic="false"`、`allowBackup="false"`）。
2. **绝不申请 `QUERY_ALL_PACKAGES`、无障碍权限或悬浮窗权限**（CI 自动校验 Manifest；`REQUEST_INSTALL_PACKAGES` 仅用于应用内下载新版 APK 后调用系统安装器）。
3. **本仓库不含任何个人地址、坐标、公司名称或绑定特定办公软件的硬编码配置**。

---

## 国产 ROM 后台与自启动提示

部分 Android 定制系统（如荣耀 MagicOS `iAware`、MIUI/HyperOS、ColorOS、OriginOS 等）默认会拦截后台进程已结束应用的静态系统广播（例如开机恢复或恢复「闹钟和提醒」权限广播）。为保障稳定提醒：

1. 请在系统的 **电池优化 / 应用启动管理** 中允许本应用 **无限制、自启动与后台活动**；
   权限健康卡中的绿勾仅代表 Android 系统已忽略本应用的电池优化。厂商自启动和后台活动开关仍需单独确认，未忽略电池优化也可以启用提醒。
2. 若曾在系统设置中关闭后重新打开「闹钟和提醒」权限，请**返回本应用首页一次**，应用将立即自动对账并恢复全部上下班闹钟。

## 构建与发布

使用 JDK 17 和 Android SDK 36，设置 `ANDROID_HOME` 后运行：

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Windows 使用 `./gradlew.bat`。默认版本为 `1.0.1`（2）。可用 `'-PshiftcueVersionName=1.0.2' '-PshiftcueVersionCode=3'` 覆盖版本。正式迭代时同步递增版本码。未提供签名配置时，R8 压缩后的 APK 位于 `app/build/outputs/apk/release/app-release-unsigned.apk`，仅供构建验证。启用本地签名需要通过环境变量同时提供 `SHIFTCUE_KEYSTORE_PATH`（仓外 JKS 绝对路径）、`SHIFTCUE_KEYSTORE_PASSWORD`、`SHIFTCUE_KEY_ALIAS` 和 `SHIFTCUE_KEY_PASSWORD`。勿把密钥或口令写入项目文件、命令行参数或日志。

发布由 GitHub Actions 的 **Release APK** 工作流执行。推送形如 `v1.0.1` 的标签会构建该提交。手动运行时构建所选分支或标签，可指定目标发布标签，留空使用所选标签或工程默认版本。已有同名附件会被替换，已有 Git 标签不会移动。每次发布前需确认所选提交和版本号。

工作流复用隐私门禁，执行单测和 Lint，再从仓库签名 Secrets 在临时目录还原签名库。通过签名、证书、包名、版本和调试标志检查后，发布 `ShiftCue-<tag>.apk` 与相应的 `.sha256`。请仅使用受信任的发布提交，限制标签创建与仓库写入权限。

**早期 Debug 包迁移**：正式包与调试包签名不同。请先通过诊断页导出配置并妥善保存，再卸载旧包、安装正式包、导入配置并重新授权。运行状态和日志不包含在配置备份内。

## 开源协议

基于 [MIT License](LICENSE) 开源。
