package com.eigenlux.roamer.audit

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class AuditLevel { PASS, WARN, FAIL }

data class AuditItem(
    val id: String,
    val title: String,
    val level: AuditLevel,
    val summary: String,
    val detail: String,
)

data class IpAuditReport(
    val overall: AuditLevel,
    val items: List<AuditItem>,
    val checkedAtMs: Long = System.currentTimeMillis(),
)

data class ExitTrace(
    val ip: String,
    val country: String,
    val detail: String = "",
)

/**
 * Pure JVM-testable evaluator for TikTok network and environment safety checks.
 */
object IpAuditEvaluator {

    val RESTRICTED_COUNTRIES: Set<String> = setOf("CN", "HK", "MO")

    private val DOMESTIC_DNS_PREFIXES: List<String> = listOf(
        "114.114.",
        "223.5.5.5",
        "223.6.6.6",
        "119.29.29.29",
        "119.28.28.28",
        "180.76.76.76",
        "1.2.4.8",
        "210.2.4.8",
        "101.226.",
        "218.30.",
        "2400:3200::",
        "2402:4e00::",
    )

    fun isDomesticChineseDns(ip: String): Boolean {
        val clean = ip.trim().lowercase(Locale.ROOT)
        if (clean.isEmpty()) return false
        return DOMESTIC_DNS_PREFIXES.any { clean.startsWith(it) || clean == it }
    }

    fun parseCloudflareTrace(body: String): ExitTrace? {
        var ip = ""
        var loc = ""
        var colo = ""
        for (line in body.lineSequence()) {
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val key = line.substring(0, idx).trim()
            val value = line.substring(idx + 1).trim()
            when (key) {
                "ip" -> ip = value
                "loc" -> loc = value.uppercase(Locale.ROOT)
                "colo" -> colo = value.uppercase(Locale.ROOT)
            }
        }
        if (ip.isEmpty() && loc.isEmpty()) return null
        return ExitTrace(ip = ip, country = loc, detail = colo)
    }

    fun evaluate(
        vpnActive: Boolean,
        proxyHost: String?,
        dnsServers: List<String>,
        ipv4: ExitTrace?,
        ipv6: ExitTrace?,
        tiktokReachable: Boolean,
        tiktokLatencyMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): IpAuditReport {
        val items = mutableListOf<AuditItem>()

        // 1. VPN / Proxy status
        val hasProxy = !proxyHost.isNullOrBlank()
        val vpnItem = when {
            vpnActive -> AuditItem(
                id = "vpn",
                title = "VPN / 代理隧道",
                level = AuditLevel.PASS,
                summary = "检测到活跃的 VPN 隧道",
                detail = if (hasProxy) "同时存在系统代理: $proxyHost" else "链路正常，建议在 TikTok 内开启「隐藏 VPN」",
            )
            hasProxy -> AuditItem(
                id = "vpn",
                title = "VPN / 代理隧道",
                level = AuditLevel.WARN,
                summary = "仅检测到 HTTP 代理，无 TUN/VPN 隧道",
                detail = "代理地址: $proxyHost\n部分 UDP/原生流量可能绕过 HTTP 代理，建议使用 TUN 模式",
            )
            else -> AuditItem(
                id = "vpn",
                title = "VPN / 代理隧道",
                level = AuditLevel.WARN,
                summary = "未检测到活跃 VPN 或系统代理",
                detail = "若为透明网关/软路由代理可忽略；否则请先连接代理再打开 TikTok",
            )
        }
        items += vpnItem

        // 2. DNS leak detection
        val domesticDns = dnsServers.filter { isDomesticChineseDns(it) }
        val dnsItem = when {
            dnsServers.isEmpty() -> AuditItem(
                id = "dns",
                title = "系统 DNS 泄漏检测",
                level = AuditLevel.WARN,
                summary = "未能读取当前网络 DNS",
                detail = "请确保已授予网络状态权限且设备已联网",
            )
            domesticDns.isNotEmpty() -> AuditItem(
                id = "dns",
                title = "系统 DNS 泄漏检测",
                level = if (vpnActive) AuditLevel.WARN else AuditLevel.FAIL,
                summary = "检测到国内 DNS: ${domesticDns.joinToString(", ")}",
                detail = "当前 DNS: ${dnsServers.joinToString(", ")}\n建议切换至 Fake-IP 或海外 DoH/DoT 防止 DNS 泄漏",
            )
            else -> AuditItem(
                id = "dns",
                title = "系统 DNS 泄漏检测",
                level = AuditLevel.PASS,
                summary = "未发现常见国内公共 DNS",
                detail = "当前 DNS: ${dnsServers.joinToString(", ")}",
            )
        }
        items += dnsItem

        // 3. IPv4 Exit Country
        val v4Cc = ipv4?.country.orEmpty()
        val v4Item = when {
            ipv4 == null -> AuditItem(
                id = "ipv4",
                title = "IPv4 出口归属地",
                level = AuditLevel.FAIL,
                summary = "IPv4 探测失败",
                detail = "无法访问 1.1.1.1 或 ipwho.is，请检查网络或代理节点",
            )
            v4Cc in RESTRICTED_COUNTRIES -> AuditItem(
                id = "ipv4",
                title = "IPv4 出口归属地",
                level = AuditLevel.FAIL,
                summary = "命中受限地区 ($v4Cc)，严禁直连 TikTok",
                detail = "出口 IP: ${ipv4.ip}${if (ipv4.detail.isNotBlank()) " · 节点 ${ipv4.detail}" else ""}",
            )
            v4Cc.isBlank() -> AuditItem(
                id = "ipv4",
                title = "IPv4 出口归属地",
                level = AuditLevel.WARN,
                summary = "已连接但无法识别国家代码",
                detail = "出口 IP: ${ipv4.ip}",
            )
            else -> AuditItem(
                id = "ipv4",
                title = "IPv4 出口归属地",
                level = AuditLevel.PASS,
                summary = "出口地区: $v4Cc",
                detail = "出口 IP: ${ipv4.ip}${if (ipv4.detail.isNotBlank()) " · 节点 ${ipv4.detail}" else ""}",
            )
        }
        items += v4Item

        // 4. IPv6 Leak & Dual-stack Consistency
        val v6Cc = ipv6?.country.orEmpty()
        val v6Item = when {
            ipv6 == null -> AuditItem(
                id = "ipv6",
                title = "IPv6 泄漏与双栈一致性",
                level = AuditLevel.PASS,
                summary = "未检测到 IPv6 出口（无双栈泄漏风险）",
                detail = "纯 IPv4 出口状态更稳定",
            )
            v6Cc in RESTRICTED_COUNTRIES -> AuditItem(
                id = "ipv6",
                title = "IPv6 泄漏与双栈一致性",
                level = AuditLevel.FAIL,
                summary = "IPv6 命中受限地区 ($v6Cc)，存在直连泄漏！",
                detail = "IPv6: ${ipv6.ip}\n建议在代理中启用 IPv6 接管或在系统中关闭 IPv6",
            )
            v4Cc.isNotBlank() && v6Cc.isNotBlank() && v4Cc != v6Cc -> AuditItem(
                id = "ipv6",
                title = "IPv6 泄漏与双栈一致性",
                level = AuditLevel.WARN,
                summary = "双栈地区不一致（IPv4: $v4Cc / IPv6: $v6Cc）",
                detail = "IPv6: ${ipv6.ip}\n双栈分流至不同国家容易触发风控或「网络不稳定」",
            )
            else -> AuditItem(
                id = "ipv6",
                title = "IPv6 泄漏与双栈一致性",
                level = AuditLevel.PASS,
                summary = "IPv6 出口与 IPv4 一致 ($v6Cc)",
                detail = "IPv6: ${ipv6.ip}",
            )
        }
        items += v6Item

        // 5. TikTok Connectivity
        val ttItem = when {
            tiktokReachable && tiktokLatencyMs <= 2000 -> AuditItem(
                id = "tiktok",
                title = "TikTok 节点连通性",
                level = AuditLevel.PASS,
                summary = "连通正常 · ${tiktokLatencyMs} ms",
                detail = "目标: https://www.tiktok.com/robots.txt",
            )
            tiktokReachable -> AuditItem(
                id = "tiktok",
                title = "TikTok 节点连通性",
                level = AuditLevel.WARN,
                summary = "连通但延迟较高 · ${tiktokLatencyMs} ms",
                detail = "高延迟可能导致视频加载缓慢或提示网络不稳定",
            )
            else -> AuditItem(
                id = "tiktok",
                title = "TikTok 节点连通性",
                level = AuditLevel.FAIL,
                summary = "无法连接到 tiktok.com",
                detail = "请检查代理节点是否可用、分流规则是否覆盖 TikTok 域名",
            )
        }
        items += ttItem

        val overall = when {
            items.any { it.level == AuditLevel.FAIL } -> AuditLevel.FAIL
            items.any { it.level == AuditLevel.WARN } -> AuditLevel.WARN
            else -> AuditLevel.PASS
        }
        return IpAuditReport(overall = overall, items = items, checkedAtMs = nowMs)
    }
}

/**
 * Live concurrent runner for the IP & environment audit card inside [com.eigenlux.roamer.ModuleSettingsActivity].
 */
object IpAudit {

    private const val TIMEOUT_MS = 5_000

    fun run(ctx: Context): IpAuditReport {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val activeNetwork = cm?.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }
        val linkProps = activeNetwork?.let { cm.getLinkProperties(it) }

        val vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        val proxyHost = runCatching {
            val sysHost = System.getProperty("http.proxyHost")
            val sysPort = System.getProperty("http.proxyPort")
            when {
                !sysHost.isNullOrBlank() -> if (!sysPort.isNullOrBlank()) "$sysHost:$sysPort" else sysHost
                cm?.defaultProxy != null -> "${cm.defaultProxy?.host}:${cm.defaultProxy?.port}"
                else -> null
            }
        }.getOrNull()
        val dnsServers = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()

        val pool = Executors.newFixedThreadPool(3)
        return try {
            val fV4 = pool.submit(Callable { fetchIpv4() })
            val fV6 = pool.submit(Callable { fetchIpv6() })
            val fTt = pool.submit(Callable { probeTikTok() })

            val v4 = runCatching { fV4.get(8, TimeUnit.SECONDS) }.getOrNull()
            val v6 = runCatching { fV6.get(8, TimeUnit.SECONDS) }.getOrNull()
            val tt = runCatching { fTt.get(8, TimeUnit.SECONDS) }.getOrDefault(false to -1L)

            IpAuditEvaluator.evaluate(
                vpnActive = vpnActive,
                proxyHost = proxyHost,
                dnsServers = dnsServers,
                ipv4 = v4,
                ipv6 = v6,
                tiktokReachable = tt.first,
                tiktokLatencyMs = tt.second,
            )
        } finally {
            pool.shutdownNow()
        }
    }

    private fun fetchIpv4(): ExitTrace? {
        httpGet("https://1.1.1.1/cdn-cgi/trace")?.let { body ->
            IpAuditEvaluator.parseCloudflareTrace(body)?.let { return it }
        }
        httpGet("https://ipwho.is/")?.let { body ->
            runCatching {
                val obj = JSONObject(body)
                if (obj.optBoolean("success", true)) {
                    val ip = obj.optString("ip", "")
                    val cc = obj.optString("country_code", "").uppercase(Locale.ROOT)
                    val city = obj.optString("city", "")
                    if (ip.isNotBlank() || cc.isNotBlank()) {
                        return ExitTrace(ip = ip, country = cc, detail = city)
                    }
                }
            }
        }
        return null
    }

    private fun fetchIpv6(): ExitTrace? {
        val body = httpGet("https://[2606:4700:4700::1111]/cdn-cgi/trace") ?: return null
        val trace = IpAuditEvaluator.parseCloudflareTrace(body) ?: return null
        return if (trace.ip.contains(':')) trace else null
    }

    private fun probeTikTok(): Pair<Boolean, Long> {
        val start = System.currentTimeMillis()
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("https://www.tiktok.com/robots.txt").openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            }
            val code = conn.responseCode
            val elapsed = System.currentTimeMillis() - start
            (code in 200..499) to elapsed
        } catch (_: Throwable) {
            false to -1L
        } finally {
            conn?.disconnect()
        }
    }

    private fun httpGet(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RoamerAudit/1.1")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
