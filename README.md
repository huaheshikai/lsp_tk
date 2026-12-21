# Roamer (LSPosed / libxposed API 102)

Roamer is a pure **libxposed API 102** LSPosed module (Kotlin + Jetpack Compose) for spoofing SIM country ISO, carrier name, MCC/MNC, network info, time zone, cell tower info, and per-app locale inside scoped target applications.

**English** · [简体中文](README.zh-CN.md)

Stack: Kotlin · Jetpack Compose · libxposed API 102 (`api` + `service`) · Haze · minSdk 31 (Android 12+)

## Key Features

- **Pure libxposed API 102**: Built on `io.github.libxposed:api:102.0.0` and `service:102.0.0` with real-time `RemotePreferences` sync. No Shizuku required and no system `CarrierConfig` mutations.
- **Comprehensive Telephony & Region Spoofing**:
  - SIM Country ISO (`getSimCountryIso`, `SubscriptionInfo.getCountryIso`, `gsm.sim.operator.iso-country`)
  - Carrier Name (`getSimOperatorName`, `getSimCarrierIdName`, `SubscriptionInfo.getCarrierName`)
  - MCC / MNC (`getSimOperator`, `SubscriptionInfo` MCC/MNC, `Resources.configuration.mcc/mnc`) with curated defaults and manual custom editing
  - Network Info (`getNetworkCountryIso`, `getNetworkOperator`, `getNetworkOperatorName`, `isNetworkRoaming`)
  - Time Zone Sync (`TimeZone.getDefault()` matched to the spoofed country's primary time zone)
  - Optional Cell Info Hiding (`getAllCellInfo()` returns empty list)
  - Per-App Locale Sync (applies target locale on app startup for enrolled packages)
- **No-SIM / Virtual Slot Support**: Automatically provides a virtual Slot 1 on Wi-Fi-only or SIM-less devices and reports `SIM_STATE_READY` + `hasIccCard() == true` to scoped apps.
- **Scoped by LSPosed**: Only affects applications checked in LSPosed's module scope.

## Requirements

- Android 12+ (`minSdk 31`)
- An LSPosed framework supporting **libxposed API 101 / 102**

## Build & Test

```bash
./gradlew :app:testDebugUnitTest    # Run JVM unit tests
./gradlew :app:assembleDebug        # Build Debug APK
```

## License

Released under the [MIT License](LICENSE).
