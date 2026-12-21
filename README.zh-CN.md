# Roamer (LSPosed / libxposed API 102)

Roamer 是一款基于 **libxposed API 102** 的纯 LSPosed 模块（Kotlin + Jetpack Compose），用于为作用域内的目标应用伪装 SIM 卡国家代码（ISO）、运营商名称、MCC/MNC、在网信息、时区、基站信息及应用级区域语言（Per-app locale）。

[English](README.md) · **简体中文**

技术栈：Kotlin · Jetpack Compose · libxposed API 102 (`api` + `service`) · Haze · minSdk 31 (Android 12+)

## 主要功能

- **纯 LSPosed 架构（API 102）**：基于 `io.github.libxposed:api:102.0.0` 与 `service:102.0.0`，通过 `RemotePreferences` 实时跨进程同步配置，无需 Shizuku，不修改系统 `CarrierConfig` 数据库。
- **全量 Telephony 与区域伪装**：
  - SIM 国家 ISO（`getSimCountryIso` / `SubscriptionInfo.getCountryIso` / `gsm.sim.operator.iso-country`）
  - 运营商名称（`getSimOperatorName` / `getSimCarrierIdName` / `SubscriptionInfo.getCarrierName`）
  - MCC / MNC（`getSimOperator` / `SubscriptionInfo.getMccString/getMncString` / `Resources.configuration.mcc/mnc`），支持自动匹配与手动自定义编辑
  - 在网信息（`getNetworkCountryIso` / `getNetworkOperator` / `getNetworkOperatorName` / `isNetworkRoaming`）
  - 时区同步（`TimeZone.getDefault()` 跟随伪装国家主时区）
  - 可选隐藏基站信息（拦截 `getAllCellInfo()` 防止从基站反查真实 MCC/MNC）
  - 应用级区域同步（在选中的应用启动时同步 `Locale`）
- **无 SIM 卡 / 虚拟卡槽支持**：在未插 SIM 卡的 Wi-Fi 设备或拔卡状态下自动提供虚拟卡槽 1，并向目标应用回报 `SIM_STATE_READY` 与 `hasIccCard() == true`。
- **按作用域生效**：在 LSPosed 中勾选哪些目标应用，就只对哪些应用生效，不影响系统其他应用与真实网络通话。
- **全球国家与运营商预设**：内置全部 ISO 3166-1 国家/地区及按用户数排序的运营商预设，支持自定义与 JSON 配置导入导出。

## 环境要求

- Android 12+ (`minSdk 31`)
- 支持 **libxposed API 101 / 102** 的 LSPosed 框架
- 安装后在 LSPosed 中启用 Roamer 并勾选需要伪装的目标应用

## 构建说明

```bash
./gradlew :app:testDebugUnitTest    # 执行 JVM 单元测试
./gradlew :app:assembleDebug        # 构建 Debug APK
```

## 开源协议

基于 [MIT License](LICENSE) 开源。
