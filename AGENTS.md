# ShiftCue

- 单模块 `:app`，包名 `io.github.lumenridge.shiftcue`，minSdk 31、compileSdk/targetSdk 36。使用 JDK 17、Android SDK 36、Gradle Wrapper 和 AGP 内置 Kotlin。Windows 用 `./gradlew.bat testDebugUnitTest lintDebug assembleDebug`，Linux 用 `./gradlew testDebugUnitTest lintDebug assembleDebug`。SDK 通过 ANDROID_HOME 或不入库的 local.properties 指定。
- 需求与边界见 [PRD](docs/prd/v1.0.md)。运行时纯本地，不引入联网、全量包查询、无障碍、悬浮窗或备份能力。测试数据用虚构值，勿提交签名材料、个人信息、真实位置与目标应用标识。
- Debug 单测以 AGP 的 `SingleArtifact.MERGED_MANIFEST` 为输入，检查依赖合并后的权限和 queries。仅允许 PRD 第 6 节权限与 AndroidX 自有的非导出接收器签名权限。
