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
- **应用内手动检查更新**：支持手动检查 GitHub Releases 新版本与更新日志，并一键跳转浏览器下载。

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
2. **绝不申请 `QUERY_ALL_PACKAGES`、`REQUEST_INSTALL_PACKAGES`、无障碍权限或悬浮窗权限**（CI 自动校验 Manifest）。
3. **本仓库不含任何个人地址、坐标、公司名称或绑定特定办公软件的硬编码配置**。

---

## 开源协议

基于 [MIT License](LICENSE) 开源。
