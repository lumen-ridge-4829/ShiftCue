# ShiftCue

- 单模块 `:app`，包名 `io.github.lumenridge.shiftcue`，minSdk 31、compileSdk/targetSdk 36。使用 JDK 17、Android SDK 36、Gradle Wrapper 和 AGP 内置 Kotlin。Windows 用 `./gradlew.bat testDebugUnitTest lintDebug assembleDebug`，Linux 用 `./gradlew testDebugUnitTest lintDebug assembleDebug`。SDK 通过 ANDROID_HOME 或不入库的 local.properties 指定。
- 需求与边界见 [PRD](docs/prd/v1.0.md)。位置、配置、诊断和日常判定留在本机。网络入口仅限用户手动检查/下载版本与刷新公开日历，禁明文、全量包查询、无障碍、悬浮窗和系统备份。测试数据用虚构值，勿提交签名材料、个人信息、真实位置与目标应用标识。
- Debug 单测以 AGP 的 `SingleArtifact.MERGED_MANIFEST` 为输入，检查依赖合并后的权限和 queries。仅允许 PRD 第 6 节权限与 AndroidX 自有的非导出接收器签名权限。
- CI 直接调用 runner 的 sdkmanager。不要依赖 setup-android@v3 默认安装的旧 tools 包，首次 CI 报 Failed to find package 'tools'。
- domain 以单调时钟纳秒过滤定位点，窗口为本地时间左闭右开，工时按实际经过的分钟计算。配置与导入年历在 data 包用同一份 Preferences DataStore 的独立键保存。JSON 配置不含去重、总开关或计时状态。
- Gradle 将仓库 calendars/ 作为 APK assets 和单测资源目录。cn-mainland.json 与 jp.json 同时是公开刷新源（schemaVersion 1）。在线缓存按地区分键、按年覆盖，声明的年度不可缺数据。SAF 存入自定义地区，兼容标准 JSON、旧 formatVersion 1 JSON 或 UTF-8 TXT（逐行 formatVersion=1、version=版本、year=年份、holiday=日期 或 workday=日期）。日期用 YYYY-MM-DD，新包只覆盖所含年度。未知年份不猜测法定工作日，单日例外优先。
- runtime.ShiftRuntime 是进程内唯一调度入口。配置、手动修正、正式点击和系统事件串行执行，通知前必须先写入 RunStore，结果不确定时不重试。停用用独立 SharedPreferences 同步提交取消意图，系统清理与 DataStore 同时成功才清除。清空日志只能操作日志键。
- 开机等广播仅重排精确闹钟，只有窗口启动闹钟可拉起前台定位。Android 的[后台启动限制](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)要求检查后台定位和系统授权。测试通知、手动打开和正式点击不得共用计时入口。
- Windows Host 上默认 FileStorage 用 File.renameTo 覆盖已有文件会失败。多次落盘重开测试用 DataStore 的 OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) 保持原子替换，Android 生产代码仍用标准 preferencesDataStore。
- UI 由 MainActivity 处理权限/系统选择器，ShiftViewModel 在 IO 调度器收集 Dashboard，配置保存走 ShiftRuntime.update 以重排闹钟。导航 600dp 起切换侧栏，间距与语义色在 ui/theme。仅依赖 material-icons-core，额外四个图标在 ui/Glyphs.kt，完整扩展包曾使 Debug APK 增加约 37 MB。
- 定位暂不可用时在监听窗内 10 分钟后再次检查，若超出窗口则保留下个工作日的启动闹钟。精确闹钟授权恢复由 BootReceiver 和 MainActivity.onResume 双路径触发同一 ShiftRuntime.recover()。#23 在荣耀 API 37 上确认，未开自启动且进程结束时系统可能跳过授权广播。冷启动时权限可能已恢复，不能只在检测到权限变化时才对账。
- 备份只读写配置，含用户选定的位置和目标应用，必须在导出前提示妥善保管。SAF 文档最大 1 MiB，先完成 UTF-8 解码和字段校验，再进入 DataStore 事务。诊断探测与监听服务独立订阅，只有正式到岗通知点击成功才能自动记起点。
- 配置 JSON 版本 2 保存 HolidayRegion 和公开 HTTPS 地址，版本 1 兼容中国大陆预设。CHINA_STATUTORY 是历史模式枚举值，实际地区取自 CalendarRules.region。文件和响应限 1 MiB，APK 单独流式下载。
- PublicHttps 使用 10 秒连接及读取超时，只有 GitHub Release 资产允许跳转到受信任的 HTTPS 资产域名。私有仓库的匿名请求可能返回 404，不配置凭据。已完成的包固定为 cacheDir/updates/ShiftCue.apk，仅以 FileProvider 只读 URI 交给系统安装器。AndroidX 的目录匹配在 Windows Host 上无法匹配反斜杠，因此本地验证编译后的 XML、越界拒绝和安装 Intent，Linux CI 还验证真实 URI。
- `./gradlew testDebugUnitTest --tests '*UiSmokeTest'` 在 Robolectric API 34 验证首启拦截、Activity 重建、320dp/1.5 倍字号和 840dp 夜间横屏。首跑需要 Maven Central 的测试运行时，依赖不进入 APK。
- 渠道创建仍申请 IMPORTANCE_HIGH。#19 的荣耀 API 37 实测新装用户未改设置时系统也会返回 IMPORTANCE_DEFAULT。通知是否可用只看运行时授权、应用总通知和渠道是否关闭，声音与横幅仅作建议。总开关检查两条提醒渠道，单次发送只检查对应渠道；首页和诊断共用恢复到前台时获取的 NotificationHealth。
- #20 的单日例外类型表单在 390dp Robolectric 环境会在 320 和 390 两种宽度间反复测量。保留关闭平台默认宽度和 24dp 水平留白。例外类型表和备注表的草稿必须使用不同的字段标识，两张空表初始文本相同，重建时曾导致 DayException 被读作 String。回归用 `./gradlew.bat testDebugUnitTest --tests '*ExceptionDialogTest' --tests '*NotificationChannelTest' --tests '*ChannelUiTest'`。
