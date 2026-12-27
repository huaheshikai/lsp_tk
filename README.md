# Roamer (Kotlin · libxposed API 102)

A headless **TikTok enhancement and environment guard module** built with Kotlin and `libxposed` API 102 (no desktop launcher icon; Simplified Chinese UI).

**English** · [简体中文](README.zh-CN.md)

## Key Features

- **No Launcher Icon · Dual UI**:
  - Open the module's own page from **LSPosed Manager → Module settings** (`ModuleSettingsActivity`): TikTok version detection, one-tap app info shortcut, GitHub update check, and live **IP & TikTok environment audit** (VPN/proxy, DNS leak, IPv4/IPv6 exit & dual-stack consistency, TikTok reachability latency).
  - Open TikTok's embedded settings menu from **Profile → Menu → Mod settings** or the button on the module page.
- **Region Spoofing & Environment Hardening**:
  - Full SIM / MCC-MNC / carrier / `getSimCarrierIdName` / network / `Configuration.mcc/mnc` / time zone / TikTok `FeatureProducer` request parameter spoofing with independent feed region.
  - **Cold-start pre-launch network guard**: warns and offers one-tap exit if VPN is off, domestic DNS leaks, or region is unset/restricted.
  - **Wi-Fi sanitization**: masks SSID/BSSID/MAC and returns empty scan results.
  - **Deep proxy hiding & unmetered network**: hides proxy properties, `getDefaultProxy`, `ProxySelector`, and `TRANSPORT_VPN`, with optional unmetered network reporting.
  - **IME isolation**: hides common Chinese IME packages from TikTok.
  - **Virtual GPS with micro-drift**: target-region city coordinates with 3-second ±5m drift and mock-flag hiding.
  - **Custom Android ID seed & one-tap reset**.
  - Location/cell tower blocking, root-check hiding, and tracker/motion blocking.
- **TikTok Enhancements**: Powered by `TiktokPatchXposed` (ad blocking, watermark-free downloads, LIVE recording, comment translation, auto-scroll, ghost mode, unsent message retention, exact timestamps, A/B flag editor, and more).

## Build & Test

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

## License & Credits

Released under the [MIT License](LICENSE). Built upon [eigenlux-ai/roamer](https://github.com/eigenlux-ai/roamer) and [hik0w/TiktokPatchXposed](https://github.com/hik0w/TiktokPatchXposed).
