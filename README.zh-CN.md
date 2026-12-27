# Roamer (Kotlin · libxposed API 102)

无桌面图标的 **TikTok 专属增强与环境隐匿模块**，基于 Kotlin + `libxposed` API 102 构建，全中文界面。

**简体中文** · [English](README.md)

## 核心特性

- **双界面分离（无桌面图标）**：
  - 从 **LSPosed Manager → 模块设置** 进入模块专属中文页面（`ModuleSettingsActivity`）：查看 TikTok 版本、一键强停跳转、检查更新，以及 **本机 IP 与 TikTok 环境体检**（VPN/代理隧道、DNS 泄漏、IPv4/IPv6 出口归属地与双栈一致性、TikTok 节点连通延迟）。
  - 从 **TikTok 个人主页 → 右上角菜单 → 模块设置** 或模块页按钮进入 TikTok 内嵌全中文增强菜单。
- **地区伪装与环境隐匿**：
  - SIM / MCC-MNC / 运营商 / `getSimCarrierIdName` / 在网信息 / `Configuration.mcc/mnc` / 时区 / TikTok 内部 `FeatureProducer` 请求参数与推荐流地区分离。
  - **冷启动断网熔断守卫**：未开 VPN、检测到国内 DNS 或地区受限时启动弹窗拦截。
  - **Wi-Fi 信息净化**：净化 SSID / BSSID / MAC 并清空附近热点扫描。
  - **深度代理隐藏与非计费网络伪装**：拦截系统代理属性、`getDefaultProxy`、`ProxySelector` 与 `TRANSPORT_VPN`，可选上报非计费网络。
  - **输入法列表隔离**：隐藏常见中文输入法包名。
  - **虚拟 GPS 坐标（含微漂移）**：基于目标地区提供城市坐标（每 3 秒 ±5 米微漂移）并隐藏模拟定位标记。
  - **自定义 Android ID 种子与一键重置**：支持输入自定义种子派生确定性 ID 或一键生成新 ID。
  - 屏蔽定位/基站信息、隐藏 Root 检测、关闭行为追踪与陀螺仪采集。
- **媒体与体验增强**：融合 `TiktokPatchXposed`（去广告、无水印原画下载、直播录制、评论翻译、自动滚动、幽灵模式、保留撤回消息、精确日期与时间、A/B 开关编辑器等）。

## 构建说明

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

## 开源协议与致谢

基于 [MIT License](LICENSE) 开源，感谢 [eigenlux-ai/roamer](https://github.com/eigenlux-ai/roamer) 与 [hik0w/TiktokPatchXposed](https://github.com/hik0w/TiktokPatchXposed)。
