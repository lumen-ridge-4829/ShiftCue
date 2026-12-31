# ShiftCue

**English** | [简体中文](README.zh-CN.md) | [日本語](README.ja.md)

[![Privacy](https://img.shields.io/badge/Location%20Data-100%25%20Local-brightgreen)](#privacy-and-security)
[![Platform](https://img.shields.io/badge/Android-12%2B%20(API%2031--36)-3DDC84)](#tech-stack)
[![Languages](https://img.shields.io/badge/Languages-EN%20%7C%20%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87%20%7C%20%E6%97%A5%E6%9C%AC%E8%AA%9E-blue)](#multilingual-support)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

**ShiftCue** is an open-source, **on-device-only, minimal-network, fully configurable** Android commute and work-duration reminder app.  
During your configured workdays and arrival window, ShiftCue detects entry into your work geofence, posts an arrival reminder, and lets you open a chosen target app with one tap. Once today's arrival time is logged, it counts down automatically using your minimum work duration and earliest off-duty time to send an off-duty reminder.

> **Compliance notice**: ShiftCue provides local geofence and scheduled reminders plus user-initiated app launches when you tap a notification. It does **not** provide automated clock-in/check-in, Accessibility auto-tapping, mock location spoofing, or any data upload.

---

## Key Features

- **100% On-Device Location and Config**: All place coordinates, rules, and diagnostic logs stay strictly on your device. Cloud backup is disabled (`allowBackup=false`), and no third-party location, map, or analytics SDKs are bundled. The `INTERNET` permission is used **only** for read-only GitHub Releases update checks/downloads and refreshing public holiday JSON calendars.
- **Trilingual Support (`v1.1.0`)**: Full **English / 简体中文 / 日本語** localization across the UI, notification channels, reminders, and diagnostics—defaulting to **Follow system** with **English** fallback, Android 13+ Per-App Language sync, and complete independence from your holiday calendar region. See [Multilingual Support](#multilingual-support).
- **Fully Configurable Rules**:
  - **Work geofence**: Custom place name, latitude/longitude (one-tap current location, manual entry, or pasted `lat,lon` coordinate parsing), trigger radius (50–1000 m), max allowed accuracy threshold (20–300 m), and conservative mode (`distance + accuracy <= radius`).
  - **Multi-region public holiday calendars (independent online refresh)**: Built-in **China Mainland (2026–2027, including statutory adjusted workdays)** and **Japan (2026–2027, National Holidays / Substitute Holidays / Citizens' Holidays)** presets, custom weekdays, and single-day date overrides (skip for leave / enable for extra shift; note limit expanded to 50 characters in `v1.1.0`). Supports one-tap online refresh from remote `calendars/*.json` (decoupled from app releases) and local SAF import; daily schedule evaluation runs 100% offline.
  - **Arrival window**: Exact alarms launch the foreground location monitor only during the configured arrival window, stopping immediately after a single trigger or at window end to save battery; rejects pre-subscription cached fixes, fixes older than 60 seconds, and mock locations.
  - **Target app**: Lists installed launcher apps via compliant `ACTION_MAIN` + `CATEGORY_LAUNCHER` queries (no `QUERY_ALL_PACKAGES`), or can be set to **Notify only (don't open app)**.
  - **Off-duty countdown**: Configurable minimum work duration and earliest off-duty time (`max(arrival + duration, earliest off-duty time)`). Defaults to the first tap on today's official arrival notification as the start time (repeat taps do not shift the timer), and supports manually logging or editing today's arrival time on the Home screen.
- **High-Reliability State Machine**: Deduplication-first persistence before posting reminders; automatic alarm recovery across reboots, time/timezone changes, app updates, and exact-alarm permission changes; strict isolation so live location checks and test notifications (`[Test]` / `[测试]` / `[テスト]`) never affect official arrival deduplication or off-duty timers.
- **Portable Configuration**: Export and import local JSON rule configurations via Android's Storage Access Framework (SAF) with zero storage permissions.
  - Legacy (`v1.0` / `v1.0.1`) configuration JSON files import losslessly into `v1.1.0` without overwriting the device's app language preference.
  - `v1.1.0` exports preserve 21–50-character date override notes intact without silent truncation.
  - Importing a `v1.1.0` export back into `v1.0` / `v1.0.1` is supported only for data expressible by older versions (all date override notes `<= 20` characters); because `v1.0.1` enforces a 20-character note limit on import, configs containing 21–50-character notes cannot be imported back into `v1.0.1`.
- **In-App Update Checks and Downloads**: Manually check GitHub Releases for newer versions and release notes, download the APK in-app (with progress tracking and SHA-256 verification when a matching `.sha256` asset is provided), and launch the system package installer via `FileProvider`.

---

## Multilingual Support

Starting in `v1.1.0`, ShiftCue provides built-in localization in **English**, **简体中文**, and **日本語** with zero external language packs or extra network requests:

| Option | Displayed Label | System Resolution & Fallback |
|---|---|---|
| **Follow system** (default) | Localized (`Follow system` / `跟随系统` / `システムに従う`) | Matches `zh-CN` / `zh-Hans` → `简体中文`, `ja` / `ja-JP` → `日本語`; **all other locales fall back to `English`** (`res/values/` baseline) |
| **Simplified Chinese** | `简体中文` (endonym) | Forces Simplified Chinese (app name: `到点打`) |
| **Japanese** | `日本語` (endonym) | Forces Japanese (app name: `ShiftCue`) |
| **English** | `English` (endonym) | Forces English (app name: `ShiftCue`) |

- **Where to switch**: Open **Tools → App Language** (directly above **Version & Updates**). Explicit language options always appear in their native names (endonyms) so you can easily switch back even if you select an unfamiliar language.
- **System language sync**: On **Android 13+ (API 33+)**, ShiftCue declares `locales_config.xml` and syncs bidirectionally with Android's system **Per-App Language** settings via `AppCompatDelegate.setApplicationLocales()`. On **Android 12 (API 31–32)**, your in-app choice persists reliably across cold restarts.
- **Independent from holiday calendars and active schedules**: Changing the app language updates only the UI, notification channels (updated in-place without deleting your custom tones or importance), and notifications. It never changes your selected public holiday calendar region, configured geofence, scheduled alarms, daily arrival deduplication state, or active off-duty countdown.

---

## Tech Stack

- **Language & UI**: Kotlin + Jetpack Compose (Material Design 3)
- **Build System**: Standard Android Gradle (Min SDK 31 / Android 12, Target SDK 36)
- **Local Storage**: Jetpack DataStore (Preferences)
- **Documentation & Workflow**:
  - v1.0 Baseline PRD & Acceptance Criteria: [docs/prd/v1.0.md](docs/prd/v1.0.md)
  - v1.1.0 Trilingual Localization PRD, Glossary & Acceptance Criteria: [docs/prd/v1.1.md](docs/prd/v1.1.md)
  - Collaboration: All requirements, bugs, and code changes are tracked and reviewed through GitHub Issues and Pull Requests.

---

## Privacy and Security

1. **Minimal network boundary**: `INTERNET` is used **only** for read-only requests to GitHub Releases and public statutory holiday JSON files—never to upload location data, rules, or device information (`usesCleartextTraffic="false"`, `allowBackup="false"`).
2. **No invasive permissions**: ShiftCue never requests `QUERY_ALL_PACKAGES`, Accessibility Services, or Overlay (`SYSTEM_ALERT_WINDOW`) permissions (enforced automatically by CI and merged-manifest unit tests; `REQUEST_INSTALL_PACKAGES` is used solely to pass an in-app-downloaded update APK to the system installer via `FileProvider`).
3. **Zero hardcoded personal data**: This repository contains no personal addresses, coordinates, company names, or hardcoded bindings to any specific workplace app.

---

## OEM Battery and Auto-Start Guidance

Some OEM Android skins (such as Honor MagicOS `iAware`, MIUI/HyperOS, ColorOS, OriginOS, etc.) block static system broadcasts (for example, boot recovery or `Alarms & reminders` permission restoration) when an app's background process has been stopped. For reliable reminders:

1. In your device's **Battery optimization / App launch management** settings, allow ShiftCue **Unrestricted battery, Auto-start, and Background activity**.  
   The green checkmark on the **Permission health** card only indicates that standard Android battery optimization is ignored for the app. OEM-specific auto-start and background activity toggles still need to be confirmed separately, and reminders can still be enabled even without battery optimization exemption.
2. If you previously disabled and later re-enabled the **Alarms & reminders** (exact alarms) permission in system settings, **open ShiftCue's Home screen once** so it immediately reconciles and restores all arrival and off-duty alarms.

---

## Build and Release

With JDK 17 and Android SDK 36 installed, set `ANDROID_HOME` (or configure an unversioned `local.properties`) and run:

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

On Windows, use `./gradlew.bat`. The current default version is `1.0.1` (`2`). You can override it with `'-PshiftcueVersionName=1.1.0' '-PshiftcueVersionCode=3'` (keep quotes around full Gradle arguments in PowerShell so dots are not parsed as task separators), and increment `versionCode` for each official release. When no signing configuration is provided, the R8-minified APK is written to `app/build/outputs/apk/release/app-release-unsigned.apk` for build verification only. To enable local release signing, set all four environment variables together: `SHIFTCUE_KEYSTORE_PATH` (absolute path to a JKS keystore outside the repository), `SHIFTCUE_KEYSTORE_PASSWORD`, `SHIFTCUE_KEY_ALIAS`, and `SHIFTCUE_KEY_PASSWORD`. Never write keys or passwords into project files, command-line arguments, or logs.

Official releases are built by the GitHub Actions **Release APK** workflow. Pushing a tag such as `v1.0.1` builds that commit. Manual dispatch builds the selected branch or tag; you may specify a target release tag or leave it blank to use the selected tag or project default version. Existing release assets with the same filename are replaced, and existing Git tags are never moved. Always verify the selected commit and version before triggering a release.

The workflow reuses the privacy guard, runs unit tests and Lint, and restores the signing keystore into a temporary directory from repository Secrets. After verifying the signature, certificate, application ID, version, and non-debuggable flag, it publishes `ShiftCue-<tag>.apk` alongside its matching `.sha256` checksum. Only trigger releases from trusted commits and restrict tag creation and repository write permissions.

**Migrating from early Debug builds**: Official release APKs use a different signing key than Debug builds. Export your configuration from the **Tools** screen and store it safely first, then uninstall the old build, install the official release APK, import your configuration, and re-grant permissions. Runtime state and diagnostic logs are not included in configuration backups.

---

## License

Released under the [MIT License](LICENSE).
