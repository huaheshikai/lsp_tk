# CLAUDE.md — Roamer

Roamer is a pure **libxposed API 102** LSPosed module (Kotlin + Jetpack Compose) for spoofing SIM country ISO, carrier display name, MCC/MNC, network info, time zone, cell tower info, and per-app locales inside scoped target applications.

## Project Metadata

- **Application ID / Namespace**: `com.eigenlux.roamer` (debug builds add `.debug`)
- **SDK Target**: `minSdk 31`, `targetSdk 36`, `compileSdk 36`
- **Language & Stack**: Kotlin 2.2.10, Jetpack Compose, libxposed API 102 (`io.github.libxposed:api:102.0.0` + `service:102.0.0`), Haze 1.7.2
- **Design**: `docs/DESIGN.md` is binding. Use the controls in `ui/Controls.kt` instead of Material's Switch, SegmentedButton, Checkbox, FilterChip, and filled/text buttons.

## Core Architectural Invariants

### libxposed API 102 Integration
- Module metadata lives in `app/src/main/resources/META-INF/xposed/module.prop` (`minApiVersion=101`, `targetApiVersion=102`) and `java_init.list` (`com.eigenlux.roamer.xposed.RoamerHookEntry`).
- `ModuleStatus` binds `XposedServiceHelper.registerListener` to track activation, framework name/API version, and `RemotePreferences`.
- `SpoofConfigStore` dual-writes JSON (`SpoofStateCodec`) to local `MODE_PRIVATE` prefs and framework `RemotePreferences` (`roamer_spoof_prefs`), syncing local state automatically on `onServiceBind`.
- `RoamerHookEntry` extends `io.github.libxposed.api.XposedModule`, listens to `RemotePreferences` changes, and installs `ExceptionMode.PROTECTIVE` interceptors in `onPackageReady` for `TelephonyManager`, `SubscriptionInfo`, `SystemProperties`, `ContextWrapper.attachBaseContext` / `Resources.getConfiguration`, and `TimeZone`.

### Virtual SIM Support
When `SubscriptionManager.activeSubscriptionInfoList` is empty, `CarrierConfigController.loadSims` synthesizes a virtual Slot 1 (`subId = 1`, `virtual = true`), and `RoamerHookEntry` reports `SIM_STATE_READY` and `hasIccCard() == true` whenever spoofing entries are present.

### Build & Test Commands
```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

### Internationalization Guidelines
- Keep `res/values/strings.xml` and `res/values-zh/strings.xml` in exact key and placeholder parity (`StringsParityTest`).
