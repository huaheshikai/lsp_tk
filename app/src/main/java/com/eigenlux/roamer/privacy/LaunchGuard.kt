package com.eigenlux.roamer.privacy


import com.eigenlux.roamer.core.*
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Bundle
import android.os.Process
import com.eigenlux.roamer.audit.IpAuditEvaluator
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Cold-start Pre-Launch Guard: warns and offers one-tap exit before TikTok connects if VPN is
 * disconnected, domestic DNS is leaking, or the spoof region is unset/restricted.
 */
object LaunchGuard {

    private val RESTRICTED_REGIONS = setOf("cn", "hk", "mo")
    private val checked = AtomicBoolean(false)

    @JvmStatic
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (!Prefs.on(Prefs.PRE_LAUNCH_GUARD)) return
                if (!checked.compareAndSet(false, true)) return
                val risks = detectRisks(app)
                if (risks.isEmpty()) return
                showWarningDialog(activity, risks)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private fun detectRisks(app: Application): List<String> = Privacy.withInternalProbe {
        val risks = mutableListOf<String>()
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val network = cm?.activeNetwork
        val caps = network?.let { cm.getNetworkCapabilities(it) }
        val linkProps = network?.let { cm.getLinkProperties(it) }

        val vpnActive = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        if (!vpnActive) {
            risks += "• 未检测到活跃 VPN / 代理隧道（存在直连暴露风险）"
        }
        val dns = linkProps?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()
        val domesticDns = dns.filter { IpAuditEvaluator.isDomesticChineseDns(it) }
        if (domesticDns.isNotEmpty() && !vpnActive) {
            risks += "• 检测到国内 DNS 泄漏：${domesticDns.joinToString(", ")}"
        }
        val region = Prefs.region().orEmpty().trim().lowercase(Locale.ROOT)
        if (region.isEmpty() || region in RESTRICTED_REGIONS) {
            risks += "• 当前未设置非受限伪装地区（${region.ifEmpty { "未设置" }}）"
        }
        risks
    }

    private fun showWarningDialog(activity: Activity, risks: List<String>) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            runCatching {
                AlertDialog.Builder(activity)
                    .setTitle("启动熔断守卫")
                    .setMessage(
                        "检测到以下高风险网络或环境状态，继续使用可能暴露真实地区：\n\n" +
                            risks.joinToString("\n"),
                    )
                    .setCancelable(false)
                    .setPositiveButton("退出 TikTok") { _, _ ->
                        activity.finishAffinity()
                        Process.killProcess(Process.myPid())
                    }
                    .setNegativeButton("忽略并继续", null)
                    .show()
            }
        }
    }
}
